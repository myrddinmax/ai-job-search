// Autenticación: contraseñas con scrypt y tokens opacos (sólo se almacena su hash).
import crypto from 'node:crypto';
import { newId } from './config.js';

const DAY = 86400000;
export const sha256 = (s) => crypto.createHash('sha256').update(s).digest('hex');

export function hashPassword(pw) {
  const salt = crypto.randomBytes(16);
  const key = crypto.scryptSync(pw, salt, 32, { N: 16384, r: 8, p: 1 });
  return `scrypt$${salt.toString('base64')}$${key.toString('base64')}`;
}

export function verifyPassword(pw, stored) {
  const [alg, salt, key] = String(stored).split('$');
  if (alg !== 'scrypt') return false;
  const k = crypto.scryptSync(pw, Buffer.from(salt, 'base64'), 32, { N: 16384, r: 8, p: 1 });
  const ref = Buffer.from(key, 'base64');
  return ref.length === k.length && crypto.timingSafeEqual(ref, k);
}

const PREFIX = { session: 'anh_s_', pat: 'anh_pat_', oauth_access: 'anh_oa_', oauth_refresh: 'anh_or_' };

export function issueToken(db, userId, kind, { label = '', clientId = null, scope = '', ttlDays = null } = {}) {
  const raw = PREFIX[kind] + crypto.randomBytes(24).toString('base64url');
  const now = Date.now();
  db.prepare('INSERT INTO tokens(hash, user_id, kind, label, client_id, scope, created_at, expires_at) VALUES (?,?,?,?,?,?,?,?)')
    .run(sha256(raw), userId, kind, label, clientId, scope, now, ttlDays ? now + ttlDays * DAY : null);
  return raw;
}

export function resolveToken(db, raw, kinds = ['session', 'pat', 'oauth_access']) {
  if (!raw) return null;
  const row = db.prepare('SELECT t.*, u.email, u.name FROM tokens t JOIN users u ON u.id = t.user_id WHERE t.hash = ?').get(sha256(raw));
  if (!row || !kinds.includes(row.kind)) return null;
  if (row.expires_at && row.expires_at < Date.now()) return null;
  db.prepare('UPDATE tokens SET last_used_at = ? WHERE hash = ?').run(Date.now(), row.hash);
  return { userId: row.user_id, email: row.email, name: row.name, kind: row.kind, scope: row.scope, clientId: row.client_id };
}

export function revokeToken(db, raw) {
  db.prepare('DELETE FROM tokens WHERE hash = ?').run(sha256(raw));
}

export function createUser(db, { email, password, name = '' }) {
  email = String(email || '').trim().toLowerCase();
  if (!/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(email)) throw httpError(400, 'Correo inválido');
  if (String(password || '').length < 8) throw httpError(400, 'La contraseña debe tener al menos 8 caracteres');
  if (db.prepare('SELECT 1 FROM users WHERE email = ?').get(email)) throw httpError(409, 'Ya existe una cuenta con ese correo');
  const id = newId();
  db.prepare('INSERT INTO users(id, email, name, pass_hash, created_at) VALUES (?,?,?,?,?)').run(id, email, name, hashPassword(password), Date.now());
  return { id, email, name };
}

export function login(db, email, password) {
  const u = db.prepare('SELECT * FROM users WHERE email = ?').get(String(email || '').trim().toLowerCase());
  if (!u || !verifyPassword(String(password || ''), u.pass_hash)) throw httpError(401, 'Correo o contraseña incorrectos');
  return { id: u.id, email: u.email, name: u.name };
}

export function httpError(status, message) {
  const e = new Error(message);
  e.status = status;
  return e;
}

export function bearer(req) {
  const h = req.headers.authorization || '';
  const m = h.match(/^Bearer\s+(.+)$/i);
  return m ? m[1].trim() : null;
}

/** Middleware Express: exige token válido y deja req.user. */
export function requireAuth(db, kinds) {
  return (req, res, next) => {
    const user = resolveToken(db, bearer(req), kinds);
    if (!user) return res.status(401).json({ error: 'No autorizado' });
    req.user = user;
    next();
  };
}
