# API del servidor

Base: `PUBLIC_URL` (o `http://localhost:8080`). Las rutas marcadas con 🔒 requieren `Authorization: Bearer <token>`. Los errores devuelven `{ "error": "mensaje" }` con el código HTTP correspondiente.

## Cuenta y tokens

| Método | Ruta | Descripción |
|---|---|---|
| POST | `/api/auth/register` | `{email, password, name}` → `{token, user}` (con límite de intentos) |
| POST | `/api/auth/login` | `{email, password}` → `{token, user}` |
| POST | `/api/auth/logout` 🔒 | Revoca el token actual |
| GET | `/api/me` 🔒 | Usuaria, perfil y metas |
| DELETE | `/api/me` 🔒 | Borra la cuenta y **todos** sus datos |
| GET / POST / DELETE | `/api/tokens` 🔒 | Lista, crea (`anh_pat_…` para ChatGPT Actions) y revoca tokens personales |

## Sincronización y datos

| Método | Ruta | Descripción |
|---|---|---|
| POST | `/api/sync/push` 🔒 | Ver abajo |
| GET | `/api/sync/pull?since=<cursor>&limit=500` 🔒 | Ver abajo |
| GET | `/api/records/:colección?from=&to=` 🔒 | Lista registros vivos, filtrados por `data.date` |
| PUT | `/api/records/:colección/:id` 🔒 | Crea o reemplaza un registro |
| DELETE | `/api/records/:colección/:id` 🔒 | Borra un registro (deja una lápida que se sincroniza) |
| GET | `/api/export` 🔒 | JSON `{format:"anahi-export", version:1, collections:{…}}`; es el mismo formato que usa la app |
| POST | `/api/import` 🔒 | Importa ese JSON con LWW: no duplica y no pisa datos más nuevos |

**`/api/sync/push`**

- Envía `{changes:[{collection, id, data, updatedAt, deleted}], device}`, con un máximo de 1000 cambios por lote.
- Responde `{results:[{id, applied, seq, server?}], cursor}`. Cuando `server` viene presente, el servidor tenía una versión más nueva y la devuelve.

**`/api/sync/pull`** responde `{changes:[…], cursor, hasMore}`.

## Resúmenes, plan y alimentos

| Método | Ruta | Descripción |
|---|---|---|
| GET | `/api/summary?date=AAAA-MM-DD` 🔒 | Consumido vs meta (kcal, macros, fibra, agua), entrenamientos, sueño, disposición, recomendaciones |
| GET | `/api/report?weeks=4` 🔒 | Comparación semana a semana |
| POST | `/api/plan/generate` 🔒 | Rutina según el perfil (`{days, minutes}` opcional) |
| POST | `/api/workout/generate` 🔒 | Sesión puntual (`{minutes, equipment, focus, energy}`) |
| GET | `/api/foods/search?q=` | Busca en la base local de 105 alimentos |
| GET | `/api/foods/barcode/:código` | Producto de Open Food Facts, con nutrientes por 100 g y por porción |
| POST | `/api/ai/food-photo` 🔒 | `{image: dataURL, hint}` → `{items[], estimated:true, notes}`; **no guarda nada**, la usuaria revisa primero |
| POST | `/api/ai/food-text` 🔒 | `{text}` → igual que la foto (con IA si está configurada, si no con el analizador local) |
| GET | `/api/ai/status` | Indica si hay IA configurada y qué modelo usa |
| POST | `/api/coach` 🔒 | `{message, image?, id?}` (`id` = UUID del mensaje de la usuaria, para no duplicarlo) → `{reply, actions[], mode:"ia"/"local", messageId}` |
| GET | `/api/catalog` | Ejercicios, alimentos y movimientos 3D |
| GET | `/api/health` | Estado del servidor |

## Herramientas compartidas (coach, MCP y Actions)

Cada herramienta está disponible de tres formas:

- como *tool* del servidor MCP (`POST /mcp`, con OAuth);
- como operación de Actions (`POST /api/actions/<nombre>`, descrita en `/openapi.json`);
- como herramienta del coach de IA.

Los argumentos se validan con zod. `GET /api/tools` las lista con su esquema.

| Herramienta | Qué hace |
|---|---|
| `get_profile` | Perfil (objetivo, equipamiento, lesiones, preferencias), metas diarias y notas que el coach recuerda |
| `update_profile` | Actualiza el perfil y recalcula las metas |
| `get_daily_summary` | Consumido vs meta del día, entrenamiento, sueño y disposición |
| `log_food` | Registra alimentos con nutrientes, marcando `estimated` y `source` |
| `search_foods` | Busca en la base local (incluye platos paraguayos), por 100 g y por porción |
| `lookup_barcode` | Producto por código de barras (Open Food Facts) |
| `log_water` | Registra agua (ml) y devuelve el progreso del día |
| `log_body` | Peso y medidas |
| `log_sleep` | Sueño (horas y calidad) y recalcula la disposición |
| `log_mood` | Ánimo y energía (1–5) |
| `get_readiness` | Disposición 0–100 y cómo ajustar el entrenamiento |
| `get_history` | Registros por tipo y rango de fechas |
| `get_progress_report` | Evolución semana a semana de las últimas N semanas |
| `search_exercises` | Biblioteca por grupo, músculo, texto o equipamiento |
| `generate_workout` | Sesión según minutos, equipamiento, energía y lesiones |
| `generate_plan` | Plan semanal según el perfil; lo guarda como rutina activa |
| `save_routine` | Guarda una rutina creada en la conversación para que aparezca en la app |
| `get_routines` | Lista las rutinas |
| `schedule_workout` | Agenda un día de rutina en el calendario |
| `log_workout` | Registra un entrenamiento con series, repeticiones y cargas |
| `get_progression` | Carga sugerida para la próxima sesión (doble progresión) |
| `remember` | Guarda un dato duradero para dar continuidad entre conversaciones |
| `delete_entry` | Borra un registro mal cargado |

## OAuth 2.1 (para ChatGPT)

| Ruta | Para qué |
|---|---|
| `/.well-known/oauth-protected-resource` (y `/mcp`) | Metadatos del recurso protegido (RFC 9728) |
| `/.well-known/oauth-authorization-server` | Metadatos del servidor de autorización (RFC 8414) |
| `POST /oauth/register` | Registro dinámico de clientes (RFC 7591) |
| `GET/POST /oauth/authorize` | Pantalla de inicio de sesión y consentimiento; PKCE S256 obligatorio |
| `POST /oauth/token` | `authorization_code` y `refresh_token` |
| `POST /oauth/revoke` | Revoca un token |
