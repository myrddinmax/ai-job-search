# Resultados de pruebas

Ejecutadas el 20/12/2026 en Linux, con JDK 21, Android SDK 36 y Node 22.

| Conjunto | Pruebas | Resultado |
|---|---|---|
| Servidor (`cd server && npm test`) | 21 | ✅ 21 pasan, 0 fallan |
| Android: lógica (`DomainTest`) | 11 | ✅ |
| Android: maniquí 3D (`MannequinTest`) | 3 | ✅ |
| Android: **integración real con el servidor** (`SyncIntegrationTest`) | 2 | ✅ (no se omitieron) |
| Android: pantallas renderizadas (`ScreenshotTest`) | 11 | ✅ |
| **Total** | **48** | **48 / 48** |

Además:

- **Compilación release** con R8 (minificación y reducción de recursos): correcta.
- **Firma** verificada con `apksigner verify` (esquema v2), con certificado `CN=Anahi, O=Anahi, C=PY` y SHA-256 `56a29f20752c7988dbdb9ba1b7e10e8241094f46b0a5bb591c30a57b741f54df`.
- **Metadatos del APK:** `com.anahi.app` 1.0.0 (versionCode 1), targetSdk 36, minSdk 26. Permisos: internet, cámara, notificaciones, vibración y Health Connect (peso y sueño).

## Qué cubre cada prueba

### Servidor (`server/test/`)

- **Autenticación:**
  - registro, login, `/me` y errores;
  - tokens personales: crear, usar y revocar.
- **Sincronización:**
  - push idempotente (reintentar no duplica), pull incremental y gana la última escritura (LWW);
  - aislamiento entre usuarias;
  - colección inválida y paginación;
  - exportar e importar en otra cuenta.
- **Herramientas:**
  - perfil → metas, comida, agua y proteína faltante;
  - validación de argumentos;
  - rutina que respeta equipamiento y lesiones;
  - sesión de 30 min con mancuernas de 10 kg;
  - progresión de cargas y reporte semanal;
  - sueño corto que baja la disposición;
  - borrado de registros;
  - búsqueda de alimentos y texto sin IA.
- **Coach por reglas (sin clave):** registra agua y responde la proteína faltante.
- **ChatGPT:**
  - 401 con metadatos de recurso protegido;
  - **flujo OAuth completo** (registro dinámico, autorización con PKCE, token) y llamadas MCP con el **cliente MCP oficial**;
  - un token personal funciona en MCP y uno de sesión no;
  - especificación OpenAPI válida, con una operación por herramienta.
- **Coach con IA** (proveedor simulado compatible con OpenAI): bucle de herramientas que registra agua y responde, y foto que devuelve estimaciones para revisar.
- **Web:** sirve la SPA y los catálogos.

### Android (`android/app/src/test/`)

- **`DomainTest`:**
  - catálogos completos;
  - metas Mifflin-St Jeor (perfil de prueba: 1830 kcal, 120 g de proteína, 2100 ml de agua), idénticas al servidor;
  - plan sin equipo y con rodilla lesionada;
  - sesión de 30 min con mancuernas;
  - doble progresión (40 → 42,5 kg; bajada a 38; curl de 8 a 9 repeticiones);
  - disposición;
  - texto → alimentos (150 g de arroz = 195 kcal);
  - etiqueta OCR por porción (30 g y 120 kcal → 400 kcal por 100 g);
  - agenda del plan y precarga con progresión;
  - **https obligatorio salvo en la red local**.
- **`MannequinTest`:**
  - **paridad numérica** con la versión web (JavaScript) del maniquí;
  - los 24 movimientos quedan sobre el piso y sin valores inválidos;
  - proyección centrada.
- **`SyncIntegrationTest`:** levanta el **servidor Node real**.
  - La app guarda datos sin conexión, inicia sesión y sincroniza.
  - Una acción "de ChatGPT" (`log_water` vía Actions) llega al teléfono.
  - Re-sincronizar da 0 cambios y no duplica nada.
  - Un conflicto editado desde la web gana por ser más nuevo.
  - Un borrado se propaga.
  - Exportar e importar con el mismo formato que la web: reimportar aplica 0 cambios.
- **`ScreenshotTest`:** renderiza las pantallas con Robolectric en modo gráfico nativo, con datos ficticios de 3 semanas. Las capturas están abajo.

## Capturas

### App Android (`capturas/`)

| | | |
|---|---|---|
| ![](capturas/00_bienvenida.png) Bienvenida | ![](capturas/01_inicio.png) Inicio | ![](capturas/02_inicio_oscuro.png) Inicio, modo oscuro |
| ![](capturas/03_entrenamiento.png) Entrenamiento | ![](capturas/04_ejercicio_3d.png) Ejercicio 3D | ![](capturas/10_ejercicio_3d_oscuro.png) Ejercicio 3D, modo oscuro |
| ![](capturas/05_nutricion.png) Nutrición | ![](capturas/06_progreso.png) Progreso | ![](capturas/07_coach.png) Coach |
| ![](capturas/08_coach_oscuro.png) Coach, modo oscuro | ![](capturas/09_ajustes.png) Ajustes | |

### Plataforma web (`capturas/web/`)

| | |
|---|---|
| ![](capturas/web/web_inicio.png) Inicio | ![](capturas/web/web_progreso_oscuro.png) Progreso, modo oscuro |
| ![](capturas/web/web_entrenamiento.png) Entrenamiento | ![](capturas/web/web_ejercicios.png) Biblioteca 3D |
| ![](capturas/web/web_nutricion.png) Nutrición | ![](capturas/web/web_coach.png) Coach |
| ![](capturas/web/web_movil.png) Web en celular | ![](capturas/web/web_ajustes.png) Ajustes |

## Cómo repetir

```bash
cd anahi/server && npm install && npm test
cd ../android && ./gradlew testDebugUnitTest          # SyncIntegrationTest busca Node 22 en /opt/node22/bin, /usr/bin o /usr/local/bin (si no está, se omite)
./gradlew recordRoborazziDebug --tests '*ScreenshotTest*'   # regenera las capturas
```

Lo que **no** se probó (dispositivo real, IA con clave real y uso dentro de ChatGPT) está detallado en [LIMITACIONES.md](LIMITACIONES.md).
