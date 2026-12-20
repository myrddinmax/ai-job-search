// Almacén sincronizable: registros JSON por colección con "última escritura gana" (LWW).
// - id: UUID generado por el cliente → reintentos idempotentes, sin duplicados.
// - updated_at: reloj del cliente (ms). Gana el mayor; empate → desempata device.
// - seq: secuencia monotónica del servidor → cursor de descarga incremental.
// - deleted: lápida (tombstone) para propagar borrados.
import { tx, nextSeq } from './db.js';
import { httpError } from './auth.js';
import { newId } from './config.js';

export const COLLECTIONS = [
  'profile', 'routine', 'plan', 'workout', 'food', 'water', 'body', 'sleep', 'mood', 'photo',
  'custom_exercise', 'coach_memory', 'coach_message', 'favorite_food',
];
const MAX_BYTES = 256 * 1024;

function check(collection, id) {
  if (!COLLECTIONS.includes(collection)) throw httpError(400, `Colección desconocida: ${collection}`);
  if (!id || typeof id !== 'string' || id.length > 64) throw httpError(400, 'id inválido');
}

function rowToChange(r) {
  return { collection: r.collection, id: r.id, data: r.deleted ? null : JSON.parse(r.data), updatedAt: r.updated_at, deleted: !!r.deleted, seq: r.seq };
}

/** Aplica un cambio con LWW. Devuelve {applied, record}. */
export function applyChange(db, userId, ch, device = '') {
  check(ch.collection, ch.id);
  const updatedAt = Number(ch.updatedAt) || Date.now();
  const deleted = !!ch.deleted;
  const data = deleted ? {} : ch.data;
  if (!deleted && (typeof data !== 'object' || data === null || Array.isArray(data))) throw httpError(400, 'data debe ser un objeto');
  const json = JSON.stringify(data);
  if (json.length > MAX_BYTES) throw httpError(413, 'Registro demasiado grande');
  const cur = db.prepare('SELECT * FROM records WHERE user_id = ? AND collection = ? AND id = ?').get(userId, ch.collection, ch.id);
  if (cur) {
    const newer = updatedAt > cur.updated_at || (updatedAt === cur.updated_at && String(device) > String(cur.device));
    if (!newer) return { applied: false, record: rowToChange(cur) };
  }
  const seq = nextSeq(db);
  db.prepare(`INSERT INTO records(user_id, collection, id, data, updated_at, deleted, device, seq) VALUES (?,?,?,?,?,?,?,?)
    ON CONFLICT(user_id, collection, id) DO UPDATE SET data=excluded.data, updated_at=excluded.updated_at, deleted=excluded.deleted, device=excluded.device, seq=excluded.seq`)
    .run(userId, ch.collection, ch.id, json, updatedAt, deleted ? 1 : 0, String(device), seq);
  return { applied: true, record: { collection: ch.collection, id: ch.id, data: deleted ? null : data, updatedAt, deleted, seq } };
}

export function push(db, userId, changes, device) {
  if (!Array.isArray(changes)) throw httpError(400, 'changes debe ser una lista');
  if (changes.length > 1000) throw httpError(413, 'Máximo 1000 cambios por lote');
  return tx(db, () => {
    const results = changes.map((c) => {
      const r = applyChange(db, userId, c, device);
      return { collection: c.collection, id: c.id, applied: r.applied, seq: r.record.seq, server: r.applied ? undefined : r.record };
    });
    return { results, cursor: currentCursor(db, userId) };
  });
}

export function currentCursor(db, userId) {
  return db.prepare('SELECT COALESCE(MAX(seq), 0) AS c FROM records WHERE user_id = ?').get(userId).c;
}

export function pull(db, userId, since = 0, limit = 500) {
  limit = Math.min(Math.max(1, Number(limit) || 500), 2000);
  const rows = db.prepare('SELECT * FROM records WHERE user_id = ? AND seq > ? ORDER BY seq LIMIT ?').all(userId, Number(since) || 0, limit + 1);
  const hasMore = rows.length > limit;
  const page = rows.slice(0, limit).map(rowToChange);
  return { changes: page, cursor: page.length ? page[page.length - 1].seq : Number(since) || 0, hasMore };
}

// ---------------------------------------------------------------- Helpers de dominio
export function upsert(db, userId, collection, data, id = newId()) {
  return tx(db, () => applyChange(db, userId, { collection, id, data, updatedAt: Date.now() }, 'server')).record;
}

export function remove(db, userId, collection, id) {
  check(collection, id);
  return tx(db, () => applyChange(db, userId, { collection, id, deleted: true, updatedAt: Date.now() }, 'server')).record;
}

export function get(db, userId, collection, id) {
  const r = db.prepare('SELECT * FROM records WHERE user_id = ? AND collection = ? AND id = ? AND deleted = 0').get(userId, collection, id);
  return r ? { id: r.id, ...JSON.parse(r.data) } : null;
}

/** Lista registros vivos; si from/to se indican, filtra por data.date (YYYY-MM-DD). */
export function list(db, userId, collection, { from, to, limit = 5000 } = {}) {
  let sql = 'SELECT id, data, updated_at FROM records WHERE user_id = ? AND collection = ? AND deleted = 0';
  const args = [userId, collection];
  if (from) { sql += " AND json_extract(data, '$.date') >= ?"; args.push(from); }
  if (to) { sql += " AND json_extract(data, '$.date') <= ?"; args.push(to); }
  sql += " ORDER BY json_extract(data, '$.date'), json_extract(data, '$.time'), updated_at LIMIT ?";
  args.push(limit);
  return db.prepare(sql).all(...args).map((r) => ({ id: r.id, ...JSON.parse(r.data), _updatedAt: r.updated_at }));
}

export function exportAll(db, userId) {
  const rows = db.prepare('SELECT * FROM records WHERE user_id = ? AND deleted = 0 ORDER BY collection, seq').all(userId);
  const out = {};
  for (const r of rows) (out[r.collection] ||= []).push({ id: r.id, updatedAt: r.updated_at, data: JSON.parse(r.data) });
  return { format: 'anahi-export', version: 1, exportedAt: new Date().toISOString(), collections: out };
}

export function importAll(db, userId, payload) {
  if (!payload || payload.format !== 'anahi-export') throw httpError(400, 'Archivo de exportación inválido');
  const changes = [];
  for (const [collection, items] of Object.entries(payload.collections || {})) {
    for (const it of items) changes.push({ collection, id: it.id, data: it.data, updatedAt: it.updatedAt });
  }
  let applied = 0;
  for (let i = 0; i < changes.length; i += 1000) applied += push(db, userId, changes.slice(i, i + 1000), 'import').results.filter((r) => r.applied).length;
  return { total: changes.length, applied };
}
