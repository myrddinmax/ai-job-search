// Especificación OpenAPI 3.1 para crear un GPT personalizado con Actions (ChatGPT Plus/Pro/Business).
import { TOOLS, jsonSchemaOf } from './tools.js';

export function openApiSpec(base) {
  const paths = {};
  for (const t of TOOLS) {
    paths[`/api/actions/${t.name}`] = {
      post: {
        operationId: t.name, summary: t.title, description: t.description.slice(0, 300),
        'x-openai-isConsequential': !t.readOnly,
        requestBody: { required: true, content: { 'application/json': { schema: jsonSchemaOf(t) } } },
        responses: { 200: { description: 'Resultado', content: { 'application/json': { schema: { type: 'object', additionalProperties: true } } } } },
      },
    };
  }
  return {
    openapi: '3.1.0',
    info: { title: 'Anahí – Fuerza que florece', version: '1.0.0', description: 'Acceso autorizado a perfil, entrenamiento, nutrición y bienestar de la usuaria.' },
    servers: [{ url: base }],
    paths,
    components: { schemas: {}, securitySchemes: { bearerAuth: { type: 'http', scheme: 'bearer' } } },
    security: [{ bearerAuth: [] }],
  };
}
