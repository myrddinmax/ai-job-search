import { test, describe, before, after } from 'node:test';
import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import { Client } from '@modelcontextprotocol/sdk/client/index.js';
import { StreamableHTTPClientTransport } from '@modelcontextprotocol/sdk/client/streamableHttp.js';
import { startServer, mockOpenAI } from './helpers.js';
import { config } from '../src/config.js';

let S;
before(async () => { S = await startServer(); });
after(async () => { await S.close(); });

async function oauthToken() {
  await S.call('POST', '/api/auth/register', { body: { email: 'oauth@test.py', password: 'clave-segura-1' } }).catch(() => {});
  const meta = (await S.call('GET', '/.well-known/oauth-authorization-server')).body;
  assert.ok(meta.code_challenge_methods_supported.includes('S256'));
  const prm = (await S.call('GET', '/.well-known/oauth-protected-resource')).body;
  assert.equal(prm.resource, S.base + '/mcp');
  const reg = await S.call('POST', '/oauth/register', { body: { client_name: 'ChatGPT', redirect_uris: ['https://chatgpt.com/connector_platform_oauth_redirect'] } });
  assert.equal(reg.status, 201);
  const verifier = crypto.randomBytes(32).toString('base64url');
  const challenge = crypto.createHash('sha256').update(verifier).digest('base64url');
  const q = new URLSearchParams({ response_type: 'code', client_id: reg.body.client_id, redirect_uri: 'https://chatgpt.com/connector_platform_oauth_redirect', code_challenge: challenge, code_challenge_method: 'S256', state: 'xyz', scope: 'anahi offline_access' });
  const pageRes = await S.call('GET', '/oauth/authorize?' + q);
  assert.match(pageRes.body, /Autorizar acceso/);
  const wrong = await S.call('POST', '/oauth/authorize', { raw: true, headers: { 'Content-Type': 'application/x-www-form-urlencoded' }, body: new URLSearchParams({ ...Object.fromEntries(q), email: 'oauth@test.py', password: 'mala-clave' }).toString() });
  assert.equal(wrong.status, 401);
  const post = await S.call('POST', '/oauth/authorize', { raw: true, headers: { 'Content-Type': 'application/x-www-form-urlencoded' }, body: new URLSearchParams({ ...Object.fromEntries(q), email: 'oauth@test.py', password: 'clave-segura-1' }).toString() });
  assert.equal(post.status, 302);
  const loc = new URL(post.headers.get('location'));
  assert.equal(loc.searchParams.get('state'), 'xyz');
  const form = (o) => ({ raw: true, headers: { 'Content-Type': 'application/x-www-form-urlencoded' }, body: new URLSearchParams(o).toString() });
  const badPkce = await S.call('POST', '/oauth/token', form({ grant_type: 'authorization_code', code: loc.searchParams.get('code'), redirect_uri: 'https://chatgpt.com/connector_platform_oauth_redirect', client_id: reg.body.client_id, code_verifier: 'x' }));
  assert.equal(badPkce.status, 400);
  // El código es de un solo uso: se repite el flujo para obtener uno nuevo
  const post2 = await S.call('POST', '/oauth/authorize', { raw: true, headers: { 'Content-Type': 'application/x-www-form-urlencoded' }, body: new URLSearchParams({ ...Object.fromEntries(q), email: 'oauth@test.py', password: 'clave-segura-1' }).toString() });
  const code = new URL(post2.headers.get('location')).searchParams.get('code');
  const tok = await S.call('POST', '/oauth/token', form({ grant_type: 'authorization_code', code, redirect_uri: 'https://chatgpt.com/connector_platform_oauth_redirect', client_id: reg.body.client_id, code_verifier: verifier }));
  assert.equal(tok.status, 200);
  assert.match(tok.body.access_token, /^anh_oa_/);
  const ref = await S.call('POST', '/oauth/token', form({ grant_type: 'refresh_token', refresh_token: tok.body.refresh_token, client_id: reg.body.client_id }));
  assert.equal(ref.status, 200);
  const reuse = await S.call('POST', '/oauth/token', form({ grant_type: 'refresh_token', refresh_token: tok.body.refresh_token, client_id: reg.body.client_id }));
  assert.equal(reuse.status, 400, 'refresh token rotado no debe reutilizarse');
  return ref.body.access_token;
}

describe('ChatGPT: OAuth + MCP', () => {
  test('401 con metadatos de recurso protegido', async () => {
    const r = await S.call('POST', '/mcp', { body: { jsonrpc: '2.0', id: 1, method: 'tools/list' } });
    assert.equal(r.status, 401);
    assert.match(r.headers.get('www-authenticate'), /resource_metadata=/);
  });
  test('flujo OAuth completo y llamadas MCP con el cliente oficial', async () => {
    const access = await oauthToken();
    const client = new Client({ name: 'test', version: '1.0.0' });
    await client.connect(new StreamableHTTPClientTransport(new URL(S.base + '/mcp'), { requestInit: { headers: { Authorization: `Bearer ${access}` } } }));
    const { tools } = await client.listTools();
    assert.equal(tools.length, 23);
    const lw = tools.find((t) => t.name === 'log_water');
    assert.equal(lw.annotations.readOnlyHint, false);
    assert.ok(lw.inputSchema.properties.ml);
    const r = await client.callTool({ name: 'log_water', arguments: { ml: 500 } });
    assert.equal(r.structuredContent.waterMl, 500);
    const food = await client.callTool({ name: 'log_food', arguments: { meal: 'cena', source: 'foto_ia', estimated: true, items: [{ name: 'Sopa paraguaya', grams: 120, kcal: 348, protein: 10.8, carbs: 33.6, fat: 19.2 }] } });
    assert.equal(food.structuredContent.ok, true);
    const s = await client.callTool({ name: 'get_daily_summary', arguments: {} });
    assert.equal(s.structuredContent.consumed.kcal, 348);
    assert.equal(s.structuredContent.estimatedShare, 100);
    const bad = await client.callTool({ name: 'log_water', arguments: { ml: 'mucho' } });
    assert.equal(bad.isError, true);
    await client.close();
  });
  test('token personal también funciona en MCP; token de sesión no', async () => {
    const { token } = await S.register();
    const pat = (await S.call('POST', '/api/tokens', { token, body: {} })).body.token;
    const init = { jsonrpc: '2.0', id: 1, method: 'initialize', params: { protocolVersion: '2025-06-18', capabilities: {}, clientInfo: { name: 'curl', version: '1' } } };
    const h = { Accept: 'application/json, text/event-stream' };
    assert.equal((await S.call('POST', '/mcp', { token: pat, body: init, headers: h })).status, 200);
    assert.equal((await S.call('POST', '/mcp', { token, body: init, headers: h })).status, 401);
  });
});

describe('GPT Actions (OpenAPI)', () => {
  test('especificación válida con una operación por herramienta', async () => {
    const spec = (await S.call('GET', '/openapi.json')).body;
    assert.equal(spec.openapi, '3.1.0');
    const ops = Object.values(spec.paths).map((p) => p.post.operationId);
    assert.equal(ops.length, 23);
    assert.ok(ops.length <= 30, 'GPT Actions admite hasta 30 operaciones');
    assert.equal(spec.components.securitySchemes.bearerAuth.scheme, 'bearer');
    const s = JSON.stringify(spec);
    assert.ok(!s.includes('$ref'), 'sin referencias para máxima compatibilidad');
  });
});

describe('coach con IA (proveedor simulado compatible con OpenAI)', () => {
  test('bucle de herramientas: registra agua y responde', async () => {
    const mock = await mockOpenAI((body, n) => {
      if (n === 1) return { role: 'assistant', content: null, tool_calls: [{ id: 'c1', type: 'function', function: { name: 'log_water', arguments: '{"ml":500}' } }] };
      const toolMsg = body.messages.find((m) => m.role === 'tool');
      const r = JSON.parse(toolMsg.content);
      return { role: 'assistant', content: `Listo, llevás ${r.waterMl} ml.` };
    });
    const prev = { ...config.ai };
    Object.assign(config.ai, { baseUrl: mock.url, apiKey: 'test' });
    try {
      const { token } = await S.register();
      await S.call('POST', '/api/actions/remember', { token, body: { text: 'Prefiere entrenar de mañana' } });
      const r = await S.call('POST', '/api/coach', { token, body: { message: 'Registrá 500 ml de agua' } });
      assert.equal(r.status, 200);
      assert.equal(r.body.mode, 'ia');
      assert.equal(r.body.reply, 'Listo, llevás 500 ml.');
      assert.deepEqual(r.body.actions.map((a) => a.tool), ['log_water']);
      const first = mock.requests[0];
      assert.equal(first.tools.length, 23);
      assert.match(first.messages[0].content, /Prefiere entrenar de mañana/);
      assert.match(first.messages[0].content, /No hagas diagnósticos médicos/);
      // Foto de comida: devuelve estimaciones sin registrar
      mock.requests.length = 0;
    } finally { Object.assign(config.ai, prev); await mock.close(); }
  });
  test('análisis de foto devuelve estimaciones para revisar', async () => {
    const mock = await mockOpenAI(() => ({ role: 'assistant', content: JSON.stringify({ items: [{ name: 'Chipa', grams: 100, kcal: 360, protein: 8, carbs: 45, fat: 16, fiber: 0.5, confidence: 'media' }], notes: 'Porción estimada' }) }));
    const prev = { ...config.ai };
    Object.assign(config.ai, { baseUrl: mock.url, apiKey: 'test', visionModel: 'vision-x' });
    try {
      const { token } = await S.register();
      const r = await S.call('POST', '/api/ai/food-photo', { token, body: { image: 'data:image/jpeg;base64,/9j/AAAA' } });
      assert.equal(r.status, 200);
      assert.equal(r.body.items[0].name, 'Chipa');
      assert.equal(r.body.items[0].estimated, true);
      assert.equal(mock.requests[0].model, 'vision-x');
      assert.equal(mock.requests[0].messages[1].content[1].image_url.url, 'data:image/jpeg;base64,/9j/AAAA');
      const s = await S.call('GET', '/api/summary', { token });
      assert.equal(s.body.consumed.kcal, 0, 'la foto no se registra sin confirmación');
    } finally { Object.assign(config.ai, prev); await mock.close(); }
  });
});

describe('plataforma web', () => {
  test('sirve la SPA y catálogos', async () => {
    const r = await S.call('GET', '/');
    assert.match(r.body, /Anahí/);
    const deep = await S.call('GET', '/nutricion');
    assert.match(deep.body, /<html/);
    const m = await S.call('GET', '/shared/motions.json');
    assert.ok(m.body.motions.squat);
    const p = await S.call('GET', '/privacidad');
    assert.equal(p.status, 200);
  });
});
