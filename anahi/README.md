# Anahí – Fuerza que florece

App de entrenamiento, nutrición y bienestar con coach de IA. Tiene tres partes que comparten los mismos datos y se sincronizan solas:

| Componente | Tecnología | Carpeta |
|---|---|---|
| App Android (APK firmado) | Kotlin · Jetpack Compose · Material 3 · Room | `android/` · APK en `dist/` |
| Plataforma web + API + base de datos | Node 22 · Express 5 · SQLite (`node:sqlite`) | `server/` (web en `server/public/`) |
| Complemento ChatGPT | Servidor MCP con OAuth 2.1 **y** GPT Actions (OpenAPI) | `server/src/mcp.js`, `oauth.js`, `openapi.js` |
| Catálogos compartidos | 41 ejercicios con animación 3D, 105 alimentos (29 paraguayos), 24 movimientos | `shared/` |

Todo es software libre o gratuito. El único costo recurrente obligatorio es el hosting del servidor, y puede ser USD 0 (ver [docs/COSTOS.md](docs/COSTOS.md)).

## Instalar rápido

1. **Android:** copiá `dist/anahi-1.0.0-arm64-v8a.apk` al teléfono y abrilo. Ese APK sirve para casi todos los teléfonos desde 2017; para equipos de 32 bits usá `anahi-1.0.0-armeabi-v7a.apk`. Android pide permitir "instalar apps desconocidas". La app funciona completa sin cuenta y sin internet.
2. **Servidor y web:** `cd server && npm install && cp .env.example .env && npm start`, y abrí <http://localhost:8080>. Con Docker: `docker compose up -d`.
3. **Sincronizar:** en la app, *Ajustes → Cuenta y sincronización*. Poné la URL del servidor y creá la cuenta (o iniciá sesión).
4. **ChatGPT:** seguí [docs/CHATGPT.md](docs/CHATGPT.md).

Paso a paso: [docs/INSTALACION.md](docs/INSTALACION.md).

## Documentación

- [INSTALACION.md](docs/INSTALACION.md): APK, servidor, Docker, HTTPS público, compilar desde el código
- [ARQUITECTURA.md](docs/ARQUITECTURA.md): componentes, protocolo de sincronización, esquema de base de datos, seguridad
- [API.md](docs/API.md): endpoints REST y las 23 herramientas compartidas (coach, MCP y Actions)
- [CHATGPT.md](docs/CHATGPT.md): conectar Anahí a ChatGPT (conector MCP o GPT personalizado)
- [PRUEBAS.md](docs/PRUEBAS.md): pruebas ejecutadas, resultados y capturas
- [COSTOS.md](docs/COSTOS.md): costo mensual de operación
- [LIMITACIONES.md](docs/LIMITACIONES.md): qué falta y qué se probó o no
- [design/identidad.md](design/identidad.md): logo, paleta, tipografías

## Estado: implementado, probado y con requisitos externos

| Función | Implementado | Probado | Necesita algo externo |
|---|---|---|---|
| Perfil, metas (Mifflin-St Jeor), kcal/macros/agua | ✅ | ✅ unitarias (Android y servidor) | – |
| Rutinas generadas, editor, cambio de ejercicio por equipo, lesiones | ✅ | ✅ unitarias | – |
| Biblioteca con animación 3D (rotar, pausar, cámara lenta, 4 ángulos) | ✅ | ✅ paridad numérica JS↔Kotlin + capturas | – |
| Registro de series/cargas, descanso automático, pausar/reanudar, calendario, progresión | ✅ | ✅ unitarias + capturas | – |
| Comida por texto/voz (analizador local) | ✅ | ✅ unitarias | Voz: reconocimiento de voz de Android |
| Comida por etiqueta (OCR en el teléfono) | ✅ | ✅ analizador; OCR de ML Kit sin probar en un dispositivo | – (ML Kit va incluido en el APK) |
| Código de barras | ✅ | ⚠️ cámara sin probar en un dispositivo | Internet (Open Food Facts) |
| Comida por **foto** con IA | ✅ | ⚠️ sin probar con una clave real | Clave de una API compatible con OpenAI, u Ollama local |
| Coach Anahí con IA y memoria | ✅ | ✅ modo sin IA probado; ⚠️ modo IA sin probar con una clave real | Clave de API (sin clave usa el coach local por reglas) |
| Peso, IMC, medidas, fotos, sueño, ánimo, gráficos, adherencia | ✅ | ✅ capturas | – |
| Recordatorios inteligentes | ✅ | ⚠️ compila; sin probar en un dispositivo | – |
| Sincronización automática Android ↔ servidor ↔ ChatGPT | ✅ | ✅ **integración real** (Android en Robolectric contra el servidor Node real) | Servidor accesible |
| Exportar / importar / respaldo | ✅ | ✅ ida y vuelta automatizada | – |
| Health Connect (peso y sueño) | ✅ opcional | ⚠️ sin probar en un dispositivo | App Health Connect |
| ChatGPT por MCP (OAuth) y por Actions (token) | ✅ | ✅ protocolo probado localmente; ⚠️ sin probar dentro de ChatGPT | URL HTTPS pública + cuenta de ChatGPT |
