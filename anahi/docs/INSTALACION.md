# Manual de instalación

## 1. App Android (APK)

**Requisito:** Android 8.0 o superior.

1. Copiá el APK de `dist/` al teléfono, por cable, Drive o WhatsApp.
   - `anahi-1.0.0-arm64-v8a.apk`: casi todos los teléfonos desde 2017.
   - `anahi-1.0.0-armeabi-v7a.apk`: teléfonos viejos de 32 bits.
   - Si no sabés cuál te corresponde, probá primero el arm64. Si Android dice "la app no es compatible", usá el otro.
2. Abrilo y aceptá *Permitir instalar apps de esta fuente*.
3. Seguí la bienvenida: datos básicos, objetivo, equipamiento y horario. Al terminar, la app calcula tus metas y arma un plan de 4 semanas.

**Integridad:** los hashes SHA-256 están en `dist/SHA256SUMS.txt`. Para verificar la firma:

```bash
apksigner verify --print-certs anahi-1.0.0-arm64-v8a.apk
```

El certificado debe ser `CN=Anahi, O=Anahi, C=PY` con SHA-256 `56a29f20…41f54df`.

**Permisos (todos opcionales y pedidos solo cuando hacen falta):**

| Permiso | Para qué |
|---|---|
| Cámara | Fotos de comida, etiquetas y código de barras |
| Micrófono | Lo pide la app de voz del sistema, no Anahí |
| Notificaciones | Recordatorios |
| Health Connect | Peso y sueño |

**Sin cuenta ni servidor** la app funciona completa: entrenamiento, 3D, nutrición por texto, voz, etiqueta y búsqueda, progreso, recordatorios y coach local. El servidor agrega:

- sincronización con la web y con ChatGPT;
- análisis de fotos con IA;
- coach con IA;
- consulta de códigos de barras.

## 2. Servidor + plataforma web

**Requisitos:** Node.js 22.13 o superior (incluye SQLite; no hay que instalar una base de datos).

```bash
cd anahi/server
npm install
cp .env.example .env          # editá PUBLIC_URL y, si querés IA, AI_API_KEY
npm start                     # http://localhost:8080
```

- La web está en la misma dirección. Creá la cuenta desde ahí o desde la app.
- **Cuenta de demostración** (opcional, con datos ficticios para ver la interfaz llena): `node scripts/seed-demo.js` crea `demo@anahi.app` / `demo-anahi-2026`. Nunca se ejecuta sola.
- Los datos quedan en `server/data/anahi.db`. Para respaldar, copiá ese archivo, o usá *Exportar* en la web o en la app.

### Variables de entorno (`.env`)

| Variable | Para qué | Obligatoria |
|---|---|---|
| `PORT` | Puerto (por defecto 8080) | no |
| `PUBLIC_URL` | URL HTTPS pública; necesaria para ChatGPT (OAuth/MCP) | solo para ChatGPT |
| `DATA_DIR` | Carpeta de la base de datos | no |
| `AI_BASE_URL`, `AI_API_KEY`, `AI_MODEL`, `AI_VISION_MODEL` | Proveedor de IA compatible con la API de OpenAI | solo para fotos y coach con IA |
| `DEFAULT_TZ` | Zona horaria (por defecto `America/Asuncion`) | no |
| `ALLOW_REGISTRATION` | `false` cierra el registro de cuentas nuevas | no |
| `OPEN_FOOD_FACTS` | `false` desactiva la búsqueda de códigos de barras | no |

**IA gratis y local:** con [Ollama](https://ollama.com) instalado, configurá

```
AI_BASE_URL=http://localhost:11434/v1
AI_MODEL=llama3.2-vision
```

No hace falta clave. La calidad es menor que la de OpenAI y necesita una PC con buena RAM o GPU.

### Con Docker

```bash
cd anahi
cp server/.env.example server/.env
docker compose up -d
```

Los datos van al volumen `anahi-data`.

### Publicarlo en internet (HTTPS)

ChatGPT y la app fuera de casa necesitan una URL HTTPS. Hay tres opciones gratuitas o baratas:

- **Cloudflare Tunnel (gratis):** expone la PC o el servidor sin abrir puertos.
  - Un túnel con nombre requiere un dominio gestionado en Cloudflare.
  - Descomentá el servicio `tunel` en `docker-compose.yml`, o ejecutá `cloudflared tunnel --url http://localhost:8080` para una prueba rápida. Esa URL cambia en cada reinicio, así que no sirve para el conector permanente de ChatGPT.
- **VPS pequeño** (1 vCPU, 1 GB) con Caddy como proxy inverso; Caddy obtiene el certificado HTTPS solo.
- Cualquier PaaS que ejecute Node 22 con un disco persistente.

Luego poné `PUBLIC_URL=https://tu-dominio` y reiniciá.

## 3. Conectar la app al servidor

En la app: *Ajustes → Cuenta y sincronización*. Escribí la URL (por ejemplo `https://anahi.tudominio.com`, o `http://192.168.0.10:8080` en la red de casa) y luego email y contraseña.

- Al iniciar sesión, los datos locales se suben y se combinan con los del servidor sin duplicarse.
- Desde ahí la sincronización es automática: después de cada cambio, cada 15 minutos y al abrir la app.

## 4. ChatGPT

Ver [CHATGPT.md](CHATGPT.md).

## 5. Compilar desde el código

**Android:** JDK 17 o superior (probado con 21) y Android SDK 36.

```bash
cd anahi/android
echo "sdk.dir=/ruta/al/android-sdk" > local.properties
./gradlew testDebugUnitTest            # pruebas
./gradlew assembleDebug                # APK de desarrollo
```

**Release firmado.** Creá tu propia clave; nunca la subas a git:

```bash
keytool -genkeypair -keystore ~/anahi-release.jks -alias anahi -keyalg RSA -keysize 4096 -validity 10000
cat > keystore.properties <<EOF
storeFile=/home/vos/anahi-release.jks
storePassword=...
keyAlias=anahi
keyPassword=...
EOF
./gradlew assembleRelease     # app/build/outputs/apk/release/app-<abi>-release.apk
```

> **Importante:** guardá la clave de firma en un lugar seguro. Android solo instala actualizaciones firmadas con la misma clave. La clave usada para los APK de `dist/` quedó fuera del repositorio, en el entorno donde se compilaron. Si vas a publicar en Play Store o a distribuir actualizaciones, generá tu propia clave como se indica arriba y reinstalá una única vez.

**Servidor:** `cd anahi/server && npm test`.
