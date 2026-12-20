// Servidor MCP (Streamable HTTP, sin estado) que expone las herramientas de Anahí a ChatGPT
// (developer mode / Apps SDK) y a cualquier cliente MCP. Autenticación: OAuth o token personal.
import { McpServer } from '@modelcontextprotocol/sdk/server/mcp.js';
import { StreamableHTTPServerTransport } from '@modelcontextprotocol/sdk/server/streamableHttp.js';
import { TOOLS, runTool } from './tools.js';
import { resolveToken, bearer } from './auth.js';
import { baseUrl } from './oauth.js';
import { SYSTEM_PROMPT } from './coach.js';

const INSTRUCTIONS = SYSTEM_PROMPT.replace('Hoy es {TODAY}.', 'Usá get_profile al comenzar para conocer a la usuaria y la fecha de hoy.') +
  '\nSi la usuaria envía una foto de un plato, identificá los alimentos, estimá porciones y nutrientes, mostralos y, tras su confirmación, registralos con log_food (source "foto_ia", estimated true).';

export function buildMcpServer(ctx) {
  const server = new McpServer({ name: 'anahi', title: 'Anahí – Fuerza que florece', version: '1.0.0' }, { instructions: INSTRUCTIONS });
  for (const t of TOOLS) {
    server.registerTool(t.name, {
      title: t.title, description: t.description, inputSchema: t.schema,
      annotations: { readOnlyHint: t.readOnly, destructiveHint: !!t.destructive, openWorldHint: t.name === 'lookup_barcode', idempotentHint: t.readOnly },
    }, async (args) => {
      try {
        const result = await runTool(ctx, t.name, args);
        return { content: [{ type: 'text', text: JSON.stringify(result) }], structuredContent: result };
      } catch (e) {
        return { isError: true, content: [{ type: 'text', text: e.message }] };
      }
    });
  }
  return server;
}

export function mcpHandler(db) {
  return async (req, res) => {
    const user = resolveToken(db, bearer(req), ['oauth_access', 'pat']);
    if (!user) {
      res.set('WWW-Authenticate', `Bearer resource_metadata="${baseUrl(req)}/.well-known/oauth-protected-resource"`);
      return res.status(401).json({ jsonrpc: '2.0', error: { code: -32001, message: 'No autorizado' }, id: null });
    }
    const server = buildMcpServer({ db, userId: user.userId });
    const transport = new StreamableHTTPServerTransport({ sessionIdGenerator: undefined, enableJsonResponse: true });
    res.on('close', () => { transport.close(); server.close(); });
    await server.connect(transport);
    await transport.handleRequest(req, res, req.body);
  };
}
