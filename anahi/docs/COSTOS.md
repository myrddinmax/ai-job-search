# Costo mensual de operación

Todo el software es libre o gratuito:

- Kotlin, Jetpack Compose, Room y ML Kit (que funciona en el teléfono, sin costo);
- Node.js, Express y SQLite;
- Open Food Facts y Health Connect.

**No hay licencias ni base de datos paga.** Los únicos costos posibles son el hosting y, si se elige, la IA por API.

## Escenarios (1 usuaria activa)

| Escenario | Qué incluye | Costo mensual |
|---|---|---|
| **Mínimo** | App sin servidor: todo funciona en el teléfono, con coach local por reglas y sin foto IA | **USD 0** |
| **Casero** | Servidor en una PC de la casa + Cloudflare Tunnel; IA por ChatGPT (conector MCP) usando la suscripción que ya tengas | **USD 0** + dominio opcional (≈ USD 1/mes prorrateado) |
| **Recomendado** | VPS pequeño + IA por API (`gpt-4.1-mini`) para foto y coach en la app | **≈ USD 5–8** |
| **IA local** | Ollama en una PC propia en lugar de la API | USD 0 en API; consume la electricidad de esa PC |

## Detalle por concepto

| Concepto | Precio | ¿Obligatorio? |
|---|---|---|
| Hosting del servidor | USD 0 en una PC propia; ≈ USD 4–6/mes un VPS básico de 1 vCPU y 1 GB (varía según el proveedor) | Solo para sincronizar y para ChatGPT |
| Dominio | ≈ USD 10–15/año | Opcional; Cloudflare Tunnel con nombre fijo lo necesita |
| Certificado HTTPS | USD 0 (Let's Encrypt vía Caddy, o Cloudflare) | – |
| IA por API (OpenAI `gpt-4.1-mini`) | USD 0,40 por 1 M de tokens de entrada; USD 1,60 por 1 M de salida | Opcional |
| Suscripción a ChatGPT | La que ya tenga la usuaria; Anahí no agrega costo | Solo para usar Anahí dentro de ChatGPT |
| Open Food Facts (códigos de barras) | Gratis | – |
| Google Play (publicar) | USD 25, pago único | Opcional; el APK se instala sin Play Store |

### Estimación del consumo de IA por API

Supuestos, medidos sobre este código:

- **Coach:** las 23 herramientas ocupan ≈ 13 000 caracteres (≈ 3500 tokens). Con las instrucciones, el perfil y los últimos 16 mensajes, cada llamada al modelo lleva ≈ 6000 tokens de entrada. Un mensaje típico hace 2 llamadas (herramienta y respuesta): ≈ 12 000 tokens de entrada y 400 de salida.
- **Foto de comida:** la imagen se reduce en el teléfono antes de enviarse. Cuesta ≈ 1200–2500 tokens de imagen, más ≈ 500 de instrucciones y ≈ 400 de salida.

| Uso | Costo por uso | Uso moderado (3 mensajes + 2 fotos por día) | Uso intenso (10 mensajes + 4 fotos por día) |
|---|---|---|---|
| Mensaje al coach | ≈ USD 0,005 | ≈ USD 0,45/mes | ≈ USD 1,50/mes |
| Foto de comida | ≈ USD 0,0015 | ≈ USD 0,09/mes | ≈ USD 0,18/mes |
| **Total IA** | | **≈ USD 0,55/mes** | **≈ USD 1,70/mes** |

OpenAI aplica *caché de prompts* automáticamente cuando el comienzo del mensaje se repite (las herramientas y las instrucciones), así que el costo real suele ser menor. Para controlar el gasto:

- poné un límite mensual en el panel de OpenAI;
- o dejá `AI_API_KEY` vacío: la app sigue funcionando con el coach local, y la IA "grande" se usa desde ChatGPT.

### Con muchas usuarias

- El servidor (SQLite) atiende a cientos de usuarias activas en el mismo VPS.
- La IA escala de forma lineal: unas 100 usuarias moderadas son ≈ USD 55/mes.
- Para más de unas mil conviene migrar a PostgreSQL y a un servidor más grande (≈ USD 20–40/mes).

> **Fuentes y vigencia:** el precio de `gpt-4.1-mini` sale de la página oficial de precios de OpenAI (<https://platform.openai.com/docs/pricing>) y fue consultado en diciembre de 2026. Los precios de VPS y dominios son rangos orientativos sin verificar para un proveedor en particular. Revisalos antes de contratar.
