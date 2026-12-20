# Limitaciones y pendientes

Una lista honesta de lo que **no** está hecho o **no** se pudo probar.

## Lo que no se pudo probar en este entorno

| Qué | Por qué | Qué sí se verificó |
|---|---|---|
| Ejecutar el APK en un teléfono o emulador | El entorno de compilación no tiene aceleración por hardware (KVM) para el emulador ni dispositivos conectados | La app compila en debug y release (R8 activado) y el APK está firmado y verificado con `apksigner`. Las 11 pantallas se renderizaron con Robolectric en modo gráfico nativo (ver `capturas/`). La sincronización corre contra el servidor real. **Hay que probar los flujos del primer uso en un dispositivo.** |
| Cámara, códigos de barras, OCR de etiquetas y voz en un dispositivo | Necesitan hardware | Los analizadores (texto de la etiqueta → nutrientes, texto o voz → alimentos) tienen pruebas unitarias. ML Kit va incluido en el APK. |
| Health Connect | Necesita la app Health Connect en un teléfono | Compila contra la API 1.1.0 y los permisos están declarados |
| Recordatorios | Necesitan un dispositivo y tiempo real | Lógica revisada; WorkManager programado |
| IA con una clave real (foto y coach) | No se usaron claves ni cuentas de pago | El bucle de herramientas y el análisis de fotos se probaron con un proveedor **simulado** compatible con OpenAI, verificando el formato de pedidos y respuestas |
| Dentro de ChatGPT | Necesita una URL HTTPS pública y una cuenta de ChatGPT | El flujo OAuth completo y las llamadas MCP se probaron con el **cliente MCP oficial** (`@modelcontextprotocol/sdk`). La especificación OpenAPI se valida en las pruebas. Una escritura "desde ChatGPT" llega a Android en la prueba de integración. |
| Imagen de Docker | No hay un servicio de Docker en el entorno | Se probó el servidor con la misma estructura de carpetas y variables que usa el `Dockerfile` |

## Limitaciones conocidas

- **Animaciones 3D estilizadas.** El maniquí es 3D real: tiene cinemática en 3 ejes y se puede rotar, hacer zoom, pausar, poner en cámara lenta y ver desde 4 ángulos. Pero es una figura geométrica, no un modelo humano con captura de movimiento.
  - 41 ejercicios usan 24 movimientos base, así que algunas variantes comparten animación (por ejemplo, los curls).
  - "Fondos en banco" usa por ahora la animación de extensión de tríceps sobre la cabeza, que es aproximada.
  - Se pueden sumar movimientos editando `shared/motions.json`, sin tocar código.
- **Las fotos de comida dan estimaciones.** La precisión depende del modelo de IA y de la foto. Por eso la app siempre muestra los valores para revisar antes de guardar y los marca como *estimados*.
- **Códigos de barras:** dependen de la cobertura de Open Food Facts, que en Paraguay es parcial. Si el producto no está, conviene escanear la etiqueta, que se lee en el teléfono sin internet.
- **Base de alimentos:** 105 alimentos locales, 29 de ellos paraguayos. Lo que no esté se resuelve con IA, etiqueta, código de barras o carga manual.
- **Voz:** usa el reconocimiento de voz del sistema Android, que en muchos teléfonos necesita internet.
- **Fotos de progreso:** quedan **solo en el teléfono** por privacidad; no se suben al servidor. Se copian al pasar a otro teléfono con la transferencia de Android, pero no a la nube.
- **Registro de entrenamientos en vivo:** solo en Android. La web muestra el plan, el historial y la biblioteca 3D, y permite editar datos.
- **Clave de firma de los APK de `dist/`:** se generó en el entorno de compilación y **no** está en el repositorio, a propósito. Para publicar actualizaciones, generá tu propia clave (ver [INSTALACION.md](INSTALACION.md#5-compilar-desde-el-código)) e instalá esa versión una vez.
- **Cuenta:** no hay recuperación de contraseña por email (haría falta un servicio de correo), ni verificación de email, ni 2FA.
- **Health Connect:** solo peso (leer y escribir) y sueño (leer). Pasos, frecuencia cardíaca y sesiones de ejercicio quedan pendientes.
- **Idioma:** solo español latinoamericano. **Plataforma:** no hay versión para iOS; la web funciona en el navegador del iPhone.
- **Servidor:** SQLite en un solo nodo. Para miles de usuarias conviene PostgreSQL (ver [ARQUITECTURA.md](ARQUITECTURA.md#escalabilidad)).

## Datos reales y datos de prueba

- La app y la web **arrancan vacías** y funcionan exclusivamente con los datos que carga la usuaria.
- Las capturas de `capturas/` usan datos **ficticios** generados por las pruebas automáticas.
- `server/scripts/seed-demo.js` crea una cuenta de demostración **solo si se ejecuta a mano**.

## Pendientes sugeridos (siguiente versión)

1. Probar en 2–3 teléfonos reales (gama baja y alta) y ajustar el rendimiento.
2. Agregar movimientos 3D propios para las variantes que hoy comparten animación.
3. Recuperar la contraseña por email y agregar 2FA opcional.
4. Ampliar Health Connect: pasos, sesiones de ejercicio y frecuencia cardíaca.
5. Widget de pantalla de inicio (agua y kcal) y atajos rápidos.
6. Publicar en Google Play (prueba interna) para que las actualizaciones sean automáticas.
7. Migrar a PostgreSQL si se abre a muchas usuarias.
