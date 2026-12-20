# Anahí dentro de ChatGPT

Hay dos formas de conectar Anahí a ChatGPT. Las dos usan las mismas 23 herramientas que el coach de la app y escriben en la misma base de datos, así que lo que registrás desde ChatGPT aparece en la app y en la web en la siguiente sincronización. Está probado automáticamente: `SyncIntegrationTest` y `integrations.test.js`.

**Requisito común:** el servidor debe estar publicado en una URL **HTTPS** pública (ver [INSTALACION.md](INSTALACION.md#publicarlo-en-internet-https)), con `PUBLIC_URL` configurada.

## Opción A: conector MCP (recomendada)

ChatGPT ve las herramientas directamente y pide permiso antes de escribir. El acceso se autoriza con tu usuario y contraseña de Anahí mediante OAuth; ChatGPT nunca ve tu contraseña.

1. En ChatGPT (web): *Configuración → Apps y conectores → Configuración avanzada → activar **Modo desarrollador***.
2. *Apps y conectores → Crear*:
   - **Nombre:** Anahí
   - **URL del servidor MCP:** `https://TU-DOMINIO/mcp`
   - **Autenticación:** OAuth (se configura solo con registro dinámico)
3. ChatGPT abre la pantalla de Anahí. Iniciá sesión y tocá **Autorizar**.
4. En un chat nuevo, activá el conector Anahí desde el menú **+** y pedí, por ejemplo:
   - *"Registrá 500 ml de agua"*
   - *"¿Cuánta proteína me falta hoy?"*
   - *"Armame una rutina de 30 minutos con dos mancuernas de 10 kg y guardala"*
   - *"Compará mis últimas 4 semanas"*
   - *"Dormí 5 horas y estoy cansada, ¿qué hago hoy?"*
   - *"Armame un menú semanal económico con comidas paraguayas"*
   - Adjuntá la foto de un plato: *"analizala y registrala"*. ChatGPT estima los valores con su propia visión y llama a `log_food` con `estimated: true`.

**Disponibilidad:** según la documentación y los foros de OpenAI, el modo desarrollador con conectores MCP propios está en beta para **Plus y Pro**, y en **Business, Enterprise y Edu** depende de que el administrador del espacio de trabajo lo habilite. Las condiciones cambian seguido; verificalas en <https://help.openai.com> antes de decidir.

**Revocar el acceso:** desde ChatGPT eliminá el conector, o en la web de Anahí, *Ajustes → ChatGPT*, revocá esa conexión.

## Opción B: GPT personalizado con Actions

Sirve si no tenés el modo desarrollador. Crear un GPT requiere un plan pago de ChatGPT.

1. En Anahí (app o web): *Ajustes → ChatGPT → Crear token*. Copiá el token `anh_pat_…`; se muestra una sola vez.
2. En ChatGPT: *Explorar GPT → Crear → Configurar → Crear nueva acción*.
3. **Importar desde URL:** `https://TU-DOMINIO/openapi.json`. Se cargan las 23 operaciones.
4. **Autenticación:** *Clave de API → Bearer*, y pegá el token.
5. **Política de privacidad:** `https://TU-DOMINIO/privacidad`.
6. **Instrucciones** sugeridas para el GPT:

   > Sos Anahí, coach de entrenamiento, nutrición y bienestar. Hablás en español latinoamericano, cálido y motivador, con frases cortas. Antes de responder sobre datos de la usuaria, consultá las herramientas: no inventes números. Distinguí siempre los valores **estimados** (fotos, descripciones) de los **verificados** (etiqueta, código de barras, balanza). Cuando analices una foto de comida, mostrá la estimación y pedí confirmación antes de llamar a `log_food`. No hagas diagnósticos médicos; ante dolor, mareos, embarazo, trastornos alimentarios o enfermedades, recomendá un profesional. Usá `remember` para guardar preferencias duraderas.

7. Guardá el GPT como **Solo yo**, porque usa tus datos personales.

**Revocar:** en la web, *Ajustes → ChatGPT*, botón **Revocar** junto al token.

## Continuidad entre conversaciones

- La herramienta `remember` guarda datos duraderos en la colección `coach_memory`, por ejemplo "prefiere entrenar a la mañana" o "no come cerdo".
- `get_profile` los devuelve al inicio de cada conversación, tanto en ChatGPT como en el coach de la app.
- El historial del chat de la app se sincroniza (`coach_message`), así que la web y el teléfono muestran la misma conversación.

## ¿Y el coach de la app? ¿Usa ChatGPT?

El coach de la app y de la web usa el proveedor configurado en el servidor (`AI_BASE_URL` y `AI_API_KEY`):

- puede ser la API de OpenAI, es decir, los mismos modelos de ChatGPT;
- o un modelo local gratuito con Ollama;
- sin clave, responde el **coach local por reglas**, que entiende agua, sueño, macros, rutinas y progreso.

La suscripción de ChatGPT y la API de OpenAI se pagan por separado. Ver [COSTOS.md](COSTOS.md).
