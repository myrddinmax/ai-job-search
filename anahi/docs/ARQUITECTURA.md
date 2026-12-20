# Documentación técnica: arquitectura

```
          ┌──────────────── Teléfono ────────────────┐
          │  App Android (Compose)                    │
          │  Room (SQLite local)  ◄── fuente de verdad│
          │  WorkManager: sync, recordatorios          │
          │  ML Kit (OCR, códigos) · CameraX · Voz     │
          │  Health Connect (opcional)                 │
          └──────────────┬────────────────────────────┘
                         │ HTTPS  /api/sync/push · /api/sync/pull   (Bearer)
          ┌──────────────▼────────────────────────────┐
          │  Servidor Node 22 · Express 5             │
          │  SQLite (node:sqlite, WAL)                │
          │  ├─ Plataforma web (SPA en /)             │
          │  ├─ API REST /api/*                       │
          │  ├─ 23 herramientas (tools.js) ───────────┼──► Coach IA (bucle de herramientas)
          │  ├─ MCP  /mcp  + OAuth 2.1 (PKCE, DCR) ───┼──► ChatGPT (conector / modo desarrollador)
          │  └─ OpenAPI /openapi.json → /api/actions ─┼──► ChatGPT (GPT personalizado con Actions)
          └──────────────┬────────────────────────────┘
                         │ opcional
              API compatible con OpenAI (OpenAI, Ollama, OpenRouter…) · Open Food Facts
```

## Principios

- **Local primero.** La app Android funciona completa sin red. Room es la fuente de verdad del teléfono, y cada cambio queda marcado como pendiente (`dirty`) hasta que el servidor lo confirma.
- **Una sola lógica para tres canales.** El coach de la app, ChatGPT por MCP y ChatGPT por Actions llaman a las **mismas 23 herramientas** (`server/src/tools.js`), validadas con zod. Un "registrá 500 ml de agua" produce exactamente el mismo registro venga de donde venga.
- **Catálogos compartidos.** `shared/*.json` (ejercicios, alimentos y movimientos 3D) se empaqueta en el APK como assets y la web lo sirve en `/shared`. El cálculo de metas, el planificador, la progresión, la disposición y el analizador de texto están portados a Kotlin. Hay pruebas que verifican que dan los mismos números que el servidor.
- **Estimado vs verificado.** Cada comida guarda `estimated: true|false` y `source` (`foto_ia`, `etiqueta`, `codigo`, `texto`, `voz`, `base`, `manual`). La interfaz los distingue, y el coach tiene instrucciones de aclarar cuándo un dato es estimado.

## Sincronización (sin duplicados ni pérdida)

**Modelo de datos.** Cada dato es un registro `(colección, id, data JSON, updatedAt, deleted)`. Las colecciones son:

`profile`, `routine`, `plan`, `workout`, `food`, `water`, `body`, `sleep`, `mood`, `photo`, `custom_exercise`, `coach_memory`, `coach_message`, `favorite_food`

**Reglas:**

1. **Los IDs los genera el cliente (UUID).** Reintentar un envío nunca crea duplicados: el mismo `id` se sobrescribe.
2. **Gana la última escritura (LWW)** según `updatedAt`. En empate gana el `device` mayor (determinista). Si el servidor rechaza un cambio por ser más viejo, devuelve su versión y el cliente la adopta.
3. **Los borrados son lápidas** (`deleted=1`), así se propagan a los demás dispositivos en lugar de "revivir".
4. **El cursor es `seq` del servidor:** un contador global monotónico, asignado en cada escritura dentro de una transacción. El *pull* pide `seq > cursor` en páginas de hasta 2000, así que nada se pierde aunque los relojes de los dispositivos difieran.
5. **Ciclo en el teléfono (`SyncManager`):**
   1. Subir los pendientes en lotes de hasta 1000.
   2. Marcar como limpios solo los que no cambiaron mientras tanto.
   3. Bajar desde el cursor.
   4. Aplicar con LWW sin pisar cambios locales más nuevos.
   5. Guardar el cursor.
6. **Cuándo se dispara:** 5 s después de cada cambio local, cada 15 min (WorkManager, con red) y al iniciar la app. También se puede forzar desde el botón de Inicio.

Esto está probado de punta a punta en `SyncIntegrationTest`: Android contra el servidor Node real, con escrituras hechas "desde ChatGPT" y un conflicto editado desde la web.

## Esquema de base de datos

### Servidor (`server/src/db.js`)

| Tabla | Columnas | Notas |
|---|---|---|
| `users` | `id` PK, `email` UNIQUE, `name`, `pass_hash`, `created_at` | contraseña con scrypt (N=16384) y sal |
| `tokens` | `hash` PK, `user_id`→users, `kind`, `label`, `client_id`, `scope`, `created_at`, `expires_at`, `last_used_at` | solo se guarda el **SHA-256** del token. `kind`: `session`, `pat`, `oauth_access`, `oauth_refresh` |
| `records` | PK(`user_id`, `collection`, `id`), `data` JSON, `updated_at`, `deleted`, `device`, `seq` | índices por `(user_id, seq)` y por `(user_id, collection, data.date)` |
| `counters` | `name` PK, `value` | `seq` global |
| `oauth_clients` | `client_id` PK, `client_secret_hash`, `name`, `redirect_uris`, `created_at` | registro dinámico de clientes (RFC 7591) |
| `oauth_codes` | `code_hash` PK, `client_id`, `user_id`, `redirect_uri`, `code_challenge`, `scope`, `expires_at` | PKCE S256, un solo uso |

Un registro pesa como máximo 256 KB. Las fotos de progreso **no** se suben: quedan solo en el teléfono, y la colección `photo` sincroniza únicamente la fecha y la nota.

### Android (`data/db/Database.kt`, Room)

Tabla `records(collection, id, date, data, updatedAt, deleted, dirty)` con PK (`collection`, `id`), índices `(collection, date)` y `(dirty)`. Tiene la misma forma que el servidor, más la marca `dirty`. Las preferencias van en DataStore, y el token de sesión en un DataStore aparte, **excluido de las copias de seguridad**.

### Forma de los datos principales (JSON en `data`)

| Colección | Campos |
|---|---|
| `profile` | `name`, `age`, `sex`, `heightCm`, `weightKg`, `activity`, `goal`, `equipment[]`, `daysPerWeek`, `minutesPerSession`, `schedule`, `injuries[]`, `dietPreferences`, `restrictions[]`, `targets{kcal, protein, carbs, fat, fiber, waterMl}`, `manualTargets` |
| `food` | `date`, `time`, `meal`, `items[{name, grams, kcal, protein, carbs, fat, fiber}]`, `estimated`, `source`, `note` |
| `water` | `date`, `ml`, `time` |
| `body` | `date`, `weightKg`, `waistCm`, `hipCm`, `chestCm`, `armCm`, `thighCm`, `bodyFatPct` |
| `sleep` | `date`, `hours`, `quality` |
| `mood` | `date`, `mood`, `energy`, `stress`, `note` |
| `routine` | `name`, `days[{name, exercises[{exerciseId, sets, reps, restSec, weightKg}]}]`, `notes` |
| `plan` | `date`, `routineId`, `dayIndex`, `done` |
| `workout` | `date`, `name`, `status` (`en_curso`, `pausado`, `terminado`), `startedAt`, `durationSec`, `exercises[{exerciseId, sets[{reps, weightKg, done}]}]` |
| `coach_message` | `role`, `text`, `at`, `actions[]` |
| `coach_memory` | `text`, `at`: lo que el coach recuerda entre conversaciones |

## Seguridad y privacidad

- **Contraseñas:** scrypt. **Tokens:** opacos, de 32 bytes aleatorios; en la base se guarda solo el hash. Hay límite de intentos en login y registro.
- **Aislamiento:** toda consulta filtra por `user_id`; hay una prueba que lo verifica (`aislamiento entre usuarias`).
- **ChatGPT:**
  - OAuth 2.1 con PKCE obligatorio, registro dinámico y metadatos RFC 8414 / RFC 9728. La usuaria inicia sesión y **autoriza explícitamente** en `/oauth/authorize`.
  - Los tokens personales (`anh_pat_…`) para Actions se pueden revocar desde *Ajustes*.
  - Los tokens de sesión de la app **no** sirven en MCP.
- **Android:**
  - Fotos en almacenamiento privado.
  - Sin permisos de ubicación ni contactos.
  - Copias de seguridad de Android limitadas a la base y las preferencias, sin token.
  - Tráfico en claro permitido solo para usar un servidor propio en la red local.
- **IA:** las fotos y mensajes se envían al proveedor configurado solo cuando la usuaria usa una función de IA. Sin clave, nada sale del servidor.
- **Salud:** el coach tiene instrucciones explícitas de no diagnosticar y de derivar a profesionales ante síntomas, dolor, embarazo o trastornos alimentarios.

## Escalabilidad

- SQLite en WAL atiende cómodamente a cientos de usuarias activas en un VPS pequeño.
- Como todo el acceso a datos pasa por `store.js` con SQL estándar, migrar a PostgreSQL implica reemplazar ese módulo y `db.js`.
- El servidor no guarda estado en memoria (salvo el límite de intentos), así que puede correr en varias instancias detrás de un balanceador una vez migrado a PostgreSQL.

## Estructura del código

```
anahi/
├─ shared/            ejercicios, alimentos y movimientos (JSON)
├─ server/
│  ├─ src/            app.js (rutas) · store.js (sync) · tools.js (23 herramientas) · coach.js · ai.js
│  │                  mcp.js · oauth.js · openapi.js · planner.js · nutrition.js · summary.js · off.js
│  ├─ public/         plataforma web (SPA sin framework, maniquí 3D en canvas)
│  └─ test/           21 pruebas (node:test)
├─ android/app/src/main/java/com/anahi/app/
│  ├─ data/           Room, DataStore, Repository, sync (ApiClient, SyncManager, SyncWorker, Remote)
│  ├─ domain/         Targets, Planner, Workouts, Summary, FoodParser, LocalCoach, Schedule
│  ├─ anim/           Mannequin.kt (cinemática del maniquí 3D)
│  ├─ media/          cámara, OCR, códigos de barras, voz, fotos
│  ├─ health/         Health Connect
│  ├─ notify/         recordatorios inteligentes
│  └─ ui/             tema, componentes (gráficos, visor 3D) y pantallas
├─ design/            identidad visual
├─ dist/              APK firmados
└─ docs/
```
