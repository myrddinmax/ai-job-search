// Cliente de la API de Anahí para la plataforma web.
const KEY = 'anahi.token';
export const auth = {
  get token() { return localStorage.getItem(KEY); },
  set token(v) { v ? localStorage.setItem(KEY, v) : localStorage.removeItem(KEY); },
};

export async function api(path, { method = 'GET', body, raw } = {}) {
  const r = await fetch(path, {
    method,
    headers: { ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}), ...(auth.token ? { Authorization: `Bearer ${auth.token}` } : {}) },
    body: body !== undefined ? JSON.stringify(body) : undefined,
  });
  if (r.status === 401 && auth.token) { auth.token = null; location.href = '/'; throw new Error('Sesión expirada'); }
  if (raw) return r;
  const j = await r.json().catch(() => ({}));
  if (!r.ok) throw new Error(j.error || `Error ${r.status}`);
  return j;
}

export const uuid = () => crypto.randomUUID();
export const records = {
  list: (c, q = {}) => api(`/api/records/${c}?${new URLSearchParams(q)}`).then((r) => r.items),
  put: (c, data, id = uuid()) => { const { id: _i, _updatedAt, ...d } = data; return api(`/api/records/${c}/${id}`, { method: 'PUT', body: d }); },
  del: (c, id) => api(`/api/records/${c}/${id}`, { method: 'DELETE' }),
};
export const tool = (name, args = {}) => api(`/api/actions/${name}`, { method: 'POST', body: args });

let catalogP;
export function catalog() {
  catalogP ||= api('/api/catalog').then((c) => ({ ...c, exById: Object.fromEntries(c.exercises.map((e) => [e.id, e])) }));
  return catalogP;
}

export function todayStr(d = new Date()) {
  const z = new Date(d.getTime() - d.getTimezoneOffset() * 60000);
  return z.toISOString().slice(0, 10);
}
export function nowTime() { return new Date().toTimeString().slice(0, 5); }
export function addDays(s, n) { const d = new Date(s + 'T12:00:00'); d.setDate(d.getDate() + n); return todayStr(d); }
export function fmtDate(s, opts = { weekday: 'long', day: 'numeric', month: 'long' }) {
  const t = new Date(s + 'T12:00:00').toLocaleDateString('es-PY', opts);
  return t.charAt(0).toUpperCase() + t.slice(1);
}
