// Aplicación Express: API REST, sincronización, IA, MCP, OAuth y plataforma web.
import express from 'express';
import path from 'node:path';
import { config, aiEnabled, ROOT, SHARED_DIR } from './config.js';
import * as auth from './auth.js';
import * as store from './store.js';
import { oauthRouter, baseUrl } from './oauth.js';
import { mcpHandler } from './mcp.js';
import { openApiSpec } from './openapi.js';
import { runTool, TOOLS } from './tools.js';
import { coachReply } from './coach.js';
import { analyzeFoodPhoto, analyzeFoodText } from './ai.js';
import { parseFoodText, searchFoods, scaleFood, EXERCISES, FOODS, MOTIONS } from './catalog.js';
import { lookupBarcode } from './off.js';
import { dailySummary, progressReport, getProfile } from './summary.js';
import { generateRoutine, buildSession } from './planner.js';

const wrap = (fn) => (req, res, next) => Promise.resolve(fn(req, res, next)).catch(next);

function rateLimit({ windowMs = 60000, max = 20 } = {}) {
  const hits = new Map();
  return (req, res, next) => {
    const k = req.ip + req.path, now = Date.now();
    const h = (hits.get(k) || []).filter((t) => now - t < windowMs);
    h.push(now); hits.set(k, h);
    if (h.length > max) return res.status(429).json({ error: 'Demasiados intentos, esperá un minuto' });
    next();
  };
}

export function createApp(db) {
  const app = express();
  app.set('trust proxy', true);
  app.disable('x-powered-by');
  app.use((req, res, next) => {
    res.set({ 'X-Content-Type-Options': 'nosniff', 'Referrer-Policy': 'no-referrer', 'X-Frame-Options': 'DENY' });
    next();
  });

  app.use(oauthRouter(db));
  app.use(express.json({ limit: '15mb' }));

  // ---------- públicos
  app.get('/api/health', (req, res) => res.json({ ok: true, name: 'Anahí', version: '1.0.0', ai: aiEnabled(), time: new Date().toISOString() }));
  app.get('/api/catalog', (req, res) => res.json({ exercises: EXERCISES, foods: FOODS, motions: MOTIONS }));
  app.use('/shared', express.static(SHARED_DIR, { maxAge: '1h' }));
  app.get('/openapi.json', (req, res) => res.json(openApiSpec(baseUrl(req))));
  app.get('/privacidad', (req, res) => res.sendFile(path.join(ROOT, 'public', 'privacidad.html')));

  // ---------- autenticación
  const lim = rateLimit({ max: Number(process.env.AUTH_RATE_LIMIT || 15) });
  app.post('/api/auth/register', lim, wrap(async (req, res) => {
    if (!config.allowRegistration) throw auth.httpError(403, 'El registro está deshabilitado en este servidor');
    const u = auth.createUser(db, req.body || {});
    res.status(201).json({ user: u, token: auth.issueToken(db, u.id, 'session', { label: req.body.device || 'web', ttlDays: 365 }) });
  }));
  app.post('/api/auth/login', lim, wrap(async (req, res) => {
    const u = auth.login(db, req.body?.email, req.body?.password);
    res.json({ user: u, token: auth.issueToken(db, u.id, 'session', { label: req.body.device || 'web', ttlDays: 365 }) });
  }));

  const needAuth = auth.requireAuth(db, ['session', 'pat', 'oauth_access']);
  const ctx = (req) => ({ db, userId: req.user.userId });

  app.post('/api/auth/logout', needAuth, (req, res) => { auth.revokeToken(db, auth.bearer(req)); res.json({ ok: true }); });
  app.get('/api/me', needAuth, (req, res) => res.json({ user: { id: req.user.userId, email: req.user.email, name: req.user.name }, profile: getProfile(db, req.user.userId), ai: aiEnabled() }));
  app.delete('/api/me', needAuth, (req, res) => {
    db.prepare('DELETE FROM users WHERE id = ?').run(req.user.userId);
    res.json({ ok: true, message: 'Cuenta y datos eliminados' });
  });

  // Tokens personales (para GPT Actions u otros clientes) y conexiones OAuth
  app.get('/api/tokens', needAuth, (req, res) => res.json({ tokens: db.prepare("SELECT substr(hash,1,12) AS id, kind, label, client_id, created_at, expires_at, last_used_at FROM tokens WHERE user_id = ? AND kind IN ('pat','oauth_access','session') ORDER BY created_at DESC").all(req.user.userId) }));
  app.post('/api/tokens', needAuth, (req, res) => res.status(201).json({ token: auth.issueToken(db, req.user.userId, 'pat', { label: String(req.body?.label || 'Token personal').slice(0, 60) }), note: 'Guardalo ahora: no se vuelve a mostrar.' }));
  app.delete('/api/tokens/:id', needAuth, (req, res) => {
    const row = db.prepare('SELECT hash, kind, client_id FROM tokens WHERE user_id = ? AND substr(hash,1,12) = ?').get(req.user.userId, req.params.id);
    if (row) {
      db.prepare('DELETE FROM tokens WHERE hash = ?').run(row.hash);
      if (row.client_id) db.prepare("DELETE FROM tokens WHERE user_id = ? AND client_id = ? AND kind = 'oauth_refresh'").run(req.user.userId, row.client_id);
    }
    res.json({ ok: !!row });
  });

  // ---------- sincronización
  app.post('/api/sync/push', needAuth, (req, res) => res.json(store.push(db, req.user.userId, req.body?.changes, String(req.body?.device || '').slice(0, 64))));
  app.get('/api/sync/pull', needAuth, (req, res) => res.json(store.pull(db, req.user.userId, req.query.since, req.query.limit)));
  app.get('/api/export', needAuth, (req, res) => {
    res.set('Content-Disposition', `attachment; filename="anahi-export-${new Date().toISOString().slice(0, 10)}.json"`);
    res.json(store.exportAll(db, req.user.userId));
  });
  app.post('/api/import', needAuth, (req, res) => res.json(store.importAll(db, req.user.userId, req.body)));
  app.get('/api/records/:collection', needAuth, (req, res) => res.json({ items: store.list(db, req.user.userId, req.params.collection, { from: req.query.from, to: req.query.to }) }));
  app.put('/api/records/:collection/:id', needAuth, (req, res) => res.json(store.upsert(db, req.user.userId, req.params.collection, req.body, req.params.id)));
  app.delete('/api/records/:collection/:id', needAuth, (req, res) => res.json(store.remove(db, req.user.userId, req.params.collection, req.params.id)));

  // ---------- resúmenes y planificación
  app.get('/api/summary', needAuth, (req, res) => res.json(dailySummary(db, req.user.userId, req.query.date)));
  app.get('/api/report', needAuth, (req, res) => res.json(progressReport(db, req.user.userId, Number(req.query.weeks) || 4)));
  app.post('/api/plan/generate', needAuth, (req, res) => res.json(generateRoutine(getProfile(db, req.user.userId), req.body || {})));
  app.post('/api/workout/generate', needAuth, wrap(async (req, res) => res.json(await runTool(ctx(req), 'generate_workout', req.body || {}))));

  // ---------- alimentos
  app.get('/api/foods/search', (req, res) => res.json({ results: searchFoods(req.query.q || '', 15) }));
  app.get('/api/foods/barcode/:code', wrap(async (req, res) => res.json(await lookupBarcode(req.params.code))));
  app.post('/api/ai/food-photo', needAuth, wrap(async (req, res) => {
    if (!req.body?.image?.startsWith('data:image/')) throw auth.httpError(400, 'Enviá image como data URL (data:image/jpeg;base64,...)');
    res.json({ ...(await analyzeFoodPhoto(req.body.image, req.body.hint)), source: 'foto_ia' });
  }));
  app.post('/api/ai/food-text', needAuth, wrap(async (req, res) => {
    const text = String(req.body?.text || '').slice(0, 2000);
    if (aiEnabled() && req.body?.useAi !== false) {
      try { return res.json({ ...(await analyzeFoodText(text)), source: 'texto_ia' }); } catch (e) { /* cae a la base local */ }
    }
    const p = parseFoodText(text);
    res.json({ items: p.items, notes: p.unknown.length ? `No reconocí: ${p.unknown.join(', ')}` : '', source: 'base' });
  }));
  app.get('/api/ai/status', (req, res) => res.json({ enabled: aiEnabled(), model: aiEnabled() ? config.ai.model : null }));

  // ---------- coach
  app.post('/api/coach', needAuth, wrap(async (req, res) => {
    const message = String(req.body?.message || '').slice(0, 4000);
    if (!message && !req.body?.image) throw auth.httpError(400, 'Mensaje vacío');
    res.json(await coachReply(ctx(req), { message: message || 'Analizá esta foto.', image: req.body?.image, clientMessageId: req.body?.id }));
  }));

  // ---------- GPT Actions y MCP
  app.post('/api/actions/:tool', needAuth, wrap(async (req, res) => res.json(await runTool(ctx(req), req.params.tool, req.body || {}))));
  app.get('/api/tools', (req, res) => res.json({ tools: TOOLS.map((t) => ({ name: t.name, title: t.title, description: t.description, readOnly: t.readOnly })) }));
  app.post('/mcp', wrap(mcpHandler(db)));
  app.all('/mcp', (req, res) => res.status(405).set('Allow', 'POST').json({ jsonrpc: '2.0', error: { code: -32000, message: 'Método no permitido' }, id: null }));

  // ---------- plataforma web (SPA)
  app.use(express.static(path.join(ROOT, 'public'), { maxAge: '10m' }));
  app.get(/^\/(?!api\/|oauth\/|mcp).*/, (req, res) => res.sendFile(path.join(ROOT, 'public', 'index.html')));

  app.use((err, req, res, _next) => {
    const status = err.status || err.statusCode || 500;
    if (status >= 500) console.error(err);
    res.status(status).json({ error: status >= 500 && !err.status ? 'Error interno' : err.message });
  });
  return app;
}
