process.env.AUTH_RATE_LIMIT = '10000';
import http from 'node:http';
import { openDb } from '../src/db.js';
import { createApp } from '../src/app.js';

export async function startServer() {
  const db = openDb(':memory:');
  const app = createApp(db);
  const server = await new Promise((r) => { const s = app.listen(0, () => r(s)); });
  const base = `http://127.0.0.1:${server.address().port}`;
  const call = async (method, path, { token, body, headers = {}, raw = false } = {}) => {
    const r = await fetch(base + path, { method, redirect: 'manual', headers: { ...(body && !raw ? { 'Content-Type': 'application/json' } : {}), ...(token ? { Authorization: `Bearer ${token}` } : {}), ...headers }, body: raw ? body : body ? JSON.stringify(body) : undefined });
    const ct = r.headers.get('content-type') || '';
    return { status: r.status, headers: r.headers, body: ct.includes('json') ? await r.json() : await r.text() };
  };
  const register = async (email = `u${Math.random().toString(36).slice(2)}@test.py`) => (await call('POST', '/api/auth/register', { body: { email, password: 'clave-segura-1', name: 'Dahiana' } })).body;
  return { db, base, call, register, close: () => new Promise((r) => server.close(r)) };
}

/** Servidor falso compatible con OpenAI que devuelve respuestas programadas. */
export async function mockOpenAI(script) {
  const requests = [];
  const server = http.createServer((req, res) => {
    let b = '';
    req.on('data', (c) => (b += c));
    req.on('end', () => {
      const body = JSON.parse(b);
      requests.push(body);
      const reply = script(body, requests.length);
      res.setHeader('Content-Type', 'application/json');
      res.end(JSON.stringify({ choices: [{ message: reply }], usage: { prompt_tokens: 10, completion_tokens: 5 } }));
    });
  });
  await new Promise((r) => server.listen(0, r));
  return { url: `http://127.0.0.1:${server.address().port}/v1`, requests, close: () => new Promise((r) => server.close(r)) };
}
