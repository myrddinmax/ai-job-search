// Servidor de autorización OAuth 2.1 mínimo (código + PKCE S256, registro dinámico RFC 7591,
// metadatos RFC 8414 / RFC 9728). Permite que ChatGPT (developer mode / Apps) acceda a los
// datos de la usuaria con su autorización explícita.
import crypto from 'node:crypto';
import express from 'express';
import { config } from './config.js';
import { sha256, issueToken, login, resolveToken } from './auth.js';

const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c]);
export const baseUrl = (req) => config.publicUrl || `${req.protocol}://${req.get('host')}`;

export function oauthRouter(db) {
  const r = express.Router();
  const asMeta = (req) => {
    const b = baseUrl(req);
    return {
      issuer: b, authorization_endpoint: `${b}/oauth/authorize`, token_endpoint: `${b}/oauth/token`, registration_endpoint: `${b}/oauth/register`,
      revocation_endpoint: `${b}/oauth/revoke`,
      response_types_supported: ['code'], grant_types_supported: ['authorization_code', 'refresh_token'],
      code_challenge_methods_supported: ['S256'], token_endpoint_auth_methods_supported: ['none', 'client_secret_post', 'client_secret_basic'],
      scopes_supported: ['anahi', 'offline_access'],
    };
  };
  r.get(['/.well-known/oauth-authorization-server', '/.well-known/oauth-authorization-server/mcp', '/.well-known/openid-configuration'], (req, res) => res.json(asMeta(req)));
  r.get(['/.well-known/oauth-protected-resource', '/.well-known/oauth-protected-resource/mcp'], (req, res) => {
    const b = baseUrl(req);
    res.json({ resource: `${b}/mcp`, authorization_servers: [b], scopes_supported: ['anahi', 'offline_access'], bearer_methods_supported: ['header'], resource_name: 'Anahí – Fuerza que florece' });
  });

  r.post('/oauth/register', express.json(), (req, res) => {
    const uris = req.body?.redirect_uris;
    if (!Array.isArray(uris) || !uris.length || !uris.every((u) => /^https:\/\/|^http:\/\/(localhost|127\.0\.0\.1)/.test(u))) return res.status(400).json({ error: 'invalid_redirect_uri' });
    const clientId = 'anh_c_' + crypto.randomBytes(12).toString('base64url');
    const method = req.body.token_endpoint_auth_method || 'none';
    let secret = null;
    if (method !== 'none') secret = crypto.randomBytes(24).toString('base64url');
    db.prepare('INSERT INTO oauth_clients(client_id, client_secret_hash, name, redirect_uris, created_at) VALUES (?,?,?,?,?)')
      .run(clientId, secret ? sha256(secret) : null, String(req.body.client_name || '').slice(0, 100), JSON.stringify(uris), Date.now());
    res.status(201).json({ client_id: clientId, ...(secret ? { client_secret: secret } : {}), client_id_issued_at: Math.floor(Date.now() / 1000), redirect_uris: uris, token_endpoint_auth_method: method, grant_types: ['authorization_code', 'refresh_token'], response_types: ['code'], client_name: req.body.client_name });
  });

  const getClient = (id) => {
    const c = db.prepare('SELECT * FROM oauth_clients WHERE client_id = ?').get(String(id || ''));
    return c ? { ...c, redirect_uris: JSON.parse(c.redirect_uris) } : null;
  };

  const page = (q, error = '') => `<!doctype html><html lang="es"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Autorizar acceso — Anahí</title>
<style>body{font-family:system-ui,sans-serif;background:#FBF7F2;color:#2B2622;display:grid;place-items:center;min-height:100vh;margin:0}form{background:#fff;padding:32px;border-radius:20px;box-shadow:0 10px 40px rgba(80,50,40,.12);width:min(380px,90vw)}h1{font-family:Georgia,serif;font-weight:500;color:#A4594A;margin:0 0 4px}p{color:#6B625B;font-size:14px}label{display:block;font-size:13px;margin-top:14px}input{width:100%;box-sizing:border-box;padding:12px;border:1px solid #E2D6C8;border-radius:12px;font-size:15px;margin-top:4px}button{margin-top:20px;width:100%;padding:13px;border:0;border-radius:12px;background:#A4594A;color:#fff;font-size:15px;cursor:pointer}.err{color:#B3261E}.scope{background:#F3ECE4;border-radius:12px;padding:10px 12px;font-size:13px}</style></head>
<body><form method="post" action="/oauth/authorize"><h1>Anahí</h1><p><strong>${esc(q.client_name || 'Una aplicación')}</strong> quiere acceder a tu perfil, registros de entrenamiento, nutrición y bienestar, y crear registros en tu nombre.</p>
<div class="scope">Podés revocar el acceso cuando quieras desde la plataforma web → Conexiones.</div>
${error ? `<p class="err">${esc(error)}</p>` : ''}
${['response_type', 'client_id', 'redirect_uri', 'code_challenge', 'code_challenge_method', 'state', 'scope', 'resource'].map((k) => `<input type="hidden" name="${k}" value="${esc(q[k])}">`).join('')}
<label>Correo<input name="email" type="email" required autocomplete="username"></label><label>Contraseña<input name="password" type="password" required autocomplete="current-password"></label>
<button type="submit">Autorizar acceso</button></form></body></html>`;

  const validate = (q) => {
    const c = getClient(q.client_id);
    if (!c) return 'Cliente OAuth desconocido';
    if (!c.redirect_uris.includes(q.redirect_uri)) return 'redirect_uri no registrada';
    if (q.response_type !== 'code') return 'response_type debe ser code';
    if (!q.code_challenge || q.code_challenge_method !== 'S256') return 'Se requiere PKCE S256';
    return null;
  };

  r.get('/oauth/authorize', (req, res) => {
    const err = validate(req.query);
    if (err) return res.status(400).send(err);
    res.set('Content-Security-Policy', "default-src 'none'; style-src 'unsafe-inline'; form-action 'self' https:");
    res.send(page({ ...req.query, client_name: getClient(req.query.client_id).name }));
  });

  r.post('/oauth/authorize', express.urlencoded({ extended: false }), (req, res) => {
    const q = req.body;
    const err = validate(q);
    if (err) return res.status(400).send(err);
    let user;
    try { user = login(db, q.email, q.password); } catch (e) { return res.status(401).send(page({ ...q, client_name: getClient(q.client_id).name }, e.message)); }
    const code = crypto.randomBytes(24).toString('base64url');
    db.prepare('INSERT INTO oauth_codes(code_hash, client_id, user_id, redirect_uri, code_challenge, scope, expires_at) VALUES (?,?,?,?,?,?,?)')
      .run(sha256(code), q.client_id, user.id, q.redirect_uri, q.code_challenge, q.scope || 'anahi', Date.now() + 5 * 60000);
    const u = new URL(q.redirect_uri);
    u.searchParams.set('code', code);
    if (q.state) u.searchParams.set('state', q.state);
    res.redirect(302, u.toString());
  });

  r.post('/oauth/token', express.urlencoded({ extended: false }), express.json(), (req, res) => {
    const b = req.body || {};
    let clientId = b.client_id, secret = b.client_secret;
    const basic = (req.headers.authorization || '').match(/^Basic\s+(.+)$/i);
    if (basic) [clientId, secret] = Buffer.from(basic[1], 'base64').toString().split(':').map(decodeURIComponent);
    const c = getClient(clientId);
    if (!c) return res.status(401).json({ error: 'invalid_client' });
    if (c.client_secret_hash && sha256(String(secret || '')) !== c.client_secret_hash) return res.status(401).json({ error: 'invalid_client' });
    const issue = (userId, scope) => ({
      access_token: issueToken(db, userId, 'oauth_access', { clientId, scope, ttlDays: 7, label: c.name || 'OAuth' }),
      token_type: 'Bearer', expires_in: 7 * 86400,
      refresh_token: issueToken(db, userId, 'oauth_refresh', { clientId, scope, ttlDays: 180, label: c.name || 'OAuth' }),
      scope,
    });
    if (b.grant_type === 'authorization_code') {
      const row = db.prepare('SELECT * FROM oauth_codes WHERE code_hash = ?').get(sha256(String(b.code || '')));
      db.prepare('DELETE FROM oauth_codes WHERE code_hash = ?').run(sha256(String(b.code || '')));
      if (!row || row.expires_at < Date.now() || row.client_id !== clientId || row.redirect_uri !== b.redirect_uri) return res.status(400).json({ error: 'invalid_grant' });
      const challenge = crypto.createHash('sha256').update(String(b.code_verifier || '')).digest('base64url');
      if (challenge !== row.code_challenge) return res.status(400).json({ error: 'invalid_grant', error_description: 'PKCE inválido' });
      return res.json(issue(row.user_id, row.scope));
    }
    if (b.grant_type === 'refresh_token') {
      const t = resolveToken(db, b.refresh_token, ['oauth_refresh']);
      if (!t || t.clientId !== clientId) return res.status(400).json({ error: 'invalid_grant' });
      db.prepare('DELETE FROM tokens WHERE hash = ?').run(sha256(b.refresh_token)); // rotación
      return res.json(issue(t.userId, t.scope));
    }
    res.status(400).json({ error: 'unsupported_grant_type' });
  });

  r.post('/oauth/revoke', express.urlencoded({ extended: false }), (req, res) => {
    if (req.body?.token) db.prepare("DELETE FROM tokens WHERE hash = ? AND kind LIKE 'oauth%'").run(sha256(req.body.token));
    res.status(200).end();
  });
  return r;
}
