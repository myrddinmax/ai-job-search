import { api, auth } from '../api.js';
import { esc, toast, guard, $, ICON } from '../ui.js';
import { state, setTheme } from '../app.js';

const EQUIP = { mancuernas: 'Mancuernas', barra: 'Barra', kettlebell: 'Kettlebell', banco: 'Banco', banda: 'Banda elástica', barra_dominadas: 'Barra de dominadas', maquina: 'Máquinas', polea: 'Polea' };
const GOALS = { perder_grasa: 'Pérdida de grasa', hipertrofia: 'Hipertrofia', fuerza: 'Fuerza', recomposicion: 'Recomposición corporal', mantenimiento: 'Mantenimiento' };
const ACT = { sedentario: 'Sedentaria', ligero: 'Ligera (1-3 días)', moderado: 'Moderada (3-5 días)', activo: 'Activa (6-7 días)', muy_activo: 'Muy activa' };

export async function render(v) {
  const [{ profile: p }, prof, tokens] = await Promise.all([api('/api/me'), api('/api/actions/get_profile', { method: 'POST', body: {} }), api('/api/tokens')]);
  const t = prof.targets, origin = location.origin;
  const sel = (name, obj, val) => `<select name="${name}">${Object.entries(obj).map(([k, n]) => `<option value="${k}" ${k === val ? 'selected' : ''}>${n}</option>`).join('')}</select>`;
  v.innerHTML = `<div class="topbar"><div><h1>Ajustes</h1><div class="sub">Perfil, metas, conexiones y datos</div></div></div>
  <div class="grid-2">
  <form class="card stack" id="pf"><h2>Perfil</h2><div class="form-grid">
    <label class="f">Nombre<input name="name" value="${esc(p.name || '')}"></label>
    <label class="f">Edad<input name="age" type="number" min="12" max="100" value="${p.age ?? ''}"></label>
    <label class="f">Sexo (para el cálculo)${sel('sex', { f: 'Femenino', m: 'Masculino' }, p.sex || 'f')}</label>
    <label class="f">Altura (cm)<input name="heightCm" type="number" min="100" max="230" value="${p.heightCm ?? ''}"></label>
    <label class="f">Peso (kg)<input name="weightKg" type="number" step="0.1" value="${p.weightKg ?? ''}"></label>
    <label class="f">Actividad${sel('activity', ACT, p.activity || 'ligero')}</label>
    <label class="f">Objetivo${sel('goal', GOALS, p.goal || 'mantenimiento')}</label>
    <label class="f">Nivel${sel('level', { 1: 'Principiante', 2: 'Intermedia', 3: 'Avanzada' }, String(p.level ?? 2))}</label>
    <label class="f">Lugar${sel('location', { casa: 'Casa', gimnasio: 'Gimnasio', ambos: 'Ambos' }, p.location || 'casa')}</label>
    <label class="f">Días por semana<input name="daysPerWeek" type="number" min="1" max="7" value="${p.daysPerWeek ?? 3}"></label>
    <label class="f">Minutos por sesión<input name="minutesPerSession" type="number" min="10" max="180" value="${p.minutesPerSession ?? 45}"></label>
    <label class="f">Zona horaria<input name="timezone" value="${esc(p.timezone || Intl.DateTimeFormat().resolvedOptions().timeZone)}"></label></div>
    <fieldset style="border:0;padding:0"><legend class="small muted">Equipamiento disponible</legend><div class="row">${Object.entries(EQUIP).map(([k, n]) => `<label class="chip"><input type="checkbox" name="eq" value="${k}" ${(p.equipment || []).includes(k) ? 'checked' : ''}> ${n}</label>`).join('')}</div></fieldset>
    <label class="f">Lesiones o limitaciones<textarea name="injuries" rows="2" placeholder="Ej.: molestia en rodilla derecha">${esc(p.injuries || '')}</textarea></label>
    <label class="f">Preferencias y restricciones alimentarias<textarea name="dietPreferences" rows="2" placeholder="Ej.: sin lactosa, no me gusta el pescado">${esc(p.dietPreferences || '')}</textarea></label>
    <h3>Metas diarias</h3><p class="small muted">Calculadas con Mifflin-St Jeor (TDEE ${t.tdee} kcal). Dejá vacío para usar el cálculo automático.</p>
    <div class="form-grid">${[['kcal', 'Calorías', t.kcal], ['protein', 'Proteína (g)', t.protein], ['carbs', 'Carbohidratos (g)', t.carbs], ['fat', 'Grasas (g)', t.fat], ['waterMl', 'Agua (ml)', t.waterMl]].map(([k, n, val]) => `<label class="f">${n}<input name="t_${k}" type="number" placeholder="${val}" value="${p.targets?.[k] ?? ''}"></label>`).join('')}</div>
    <div class="row"><button class="btn">Guardar perfil</button></div></form>
  <div class="stack">
    <div class="card stack"><h2>Conectar con ChatGPT</h2>
      <p class="small">Opción A — <b>App/conector MCP</b> (ChatGPT con modo desarrollador): agregá esta URL y elegí OAuth. Vas a autorizar con tu correo y contraseña.</p><code class="copy">${origin}/mcp</code>
      <p class="small">Opción B — <b>GPT personalizado con Actions</b>: importá el esquema y usá autenticación «API Key → Bearer» con un token personal.</p><code class="copy">${origin}/openapi.json</code>
      <p class="small muted">ChatGPT necesita que el servidor sea accesible por HTTPS público. Ver docs/CHATGPT.md.</p>
      <div class="row"><button class="btn soft" id="pat">${ICON.plus} Crear token personal</button></div><div id="patv"></div>
      <h3>Accesos activos</h3><ul class="list">${tokens.tokens.map((tk) => `<li><div>${esc(tk.label || tk.kind)} <span class="badge">${{ session: 'sesión', pat: 'token personal', oauth_access: 'OAuth' }[tk.kind]}</span><div class="small muted">Creado ${new Date(tk.created_at).toLocaleDateString('es-PY')}${tk.last_used_at ? ' · último uso ' + new Date(tk.last_used_at).toLocaleDateString('es-PY') : ''}</div></div><button class="btn ghost sm" data-rv="${tk.id}">Revocar</button></li>`).join('')}</ul></div>
    <div class="card stack"><h2>Apariencia</h2><div class="row">${[['auto', 'Automático'], ['light', 'Claro'], ['dark', 'Oscuro']].map(([k, n]) => `<button class="chip ${(localStorage.getItem('anahi.theme') || 'auto') === k ? 'on' : ''}" data-th="${k}">${n}</button>`).join('')}</div></div>
    <div class="card stack"><h2>Datos</h2><p class="small muted">Exportá una copia completa (JSON) o importala en otra cuenta o servidor. La app Android también guarda una copia local y sincroniza automáticamente.</p>
      <div class="row"><button class="btn soft" id="exp">Exportar</button><label class="btn soft">Importar<input type="file" accept="application/json" id="imp" hidden></label><button class="btn ghost" id="out">Cerrar sesión</button></div>
      <details><summary class="small" style="color:var(--danger)">Eliminar cuenta</summary><p class="small">Se borran tu cuenta y todos tus registros del servidor de forma permanente.</p><button class="btn danger sm" id="delacc">Eliminar definitivamente</button></details>
      <p class="small"><a href="/privacidad">Política de privacidad</a></p></div>
  </div></div>`;
  $('#pf', v).onsubmit = async (e) => {
    e.preventDefault();
    const fd = new FormData(e.target), o = {};
    for (const [k, val] of fd) if (!k.startsWith('t_') && k !== 'eq' && val !== '') o[k] = ['age', 'heightCm', 'weightKg', 'daysPerWeek', 'minutesPerSession', 'level'].includes(k) ? Number(val) : val;
    o.equipment = fd.getAll('eq');
    o.targets = {};
    for (const k of ['kcal', 'protein', 'carbs', 'fat', 'waterMl']) if (fd.get('t_' + k)) o.targets[k] = Number(fd.get('t_' + k));
    const cur = (await api('/api/me')).profile;
    await guard(() => api('/api/records/profile/me', { method: 'PUT', body: { ...cur, ...o } }), 'Perfil guardado ✓');
    if (o.weightKg && o.weightKg !== cur.weightKg) await api('/api/actions/log_body', { method: 'POST', body: { weightKg: o.weightKg } });
    state.me = await api('/api/me');
    render(v);
  };
  $('#pat', v).onclick = async () => { const r = await api('/api/tokens', { method: 'POST', body: { label: 'ChatGPT Actions' } }); $('#patv', v).innerHTML = `<p class="small">${esc(r.note)}</p><code class="copy">${esc(r.token)}</code>`; };
  v.querySelectorAll('[data-rv]').forEach((b) => (b.onclick = async () => { await api(`/api/tokens/${b.dataset.rv}`, { method: 'DELETE' }); toast('Acceso revocado'); render(v); }));
  v.querySelectorAll('[data-th]').forEach((b) => (b.onclick = () => { setTheme(b.dataset.th); render(v); }));
  $('#exp', v).onclick = async () => {
    const r = await api('/api/export', { raw: true });
    const a = Object.assign(document.createElement('a'), { href: URL.createObjectURL(await r.blob()), download: `anahi-export-${new Date().toISOString().slice(0, 10)}.json` });
    a.click();
  };
  $('#imp', v).onchange = async (e) => {
    const data = JSON.parse(await e.target.files[0].text());
    const r = await guard(() => api('/api/import', { method: 'POST', body: data }));
    toast(`Importados ${r.applied} de ${r.total} registros`);
  };
  $('#out', v).onclick = async () => { await api('/api/auth/logout', { method: 'POST' }).catch(() => {}); auth.token = null; location.href = '/'; };
  $('#delacc', v).onclick = async () => { if (prompt('Escribí ELIMINAR para confirmar') !== 'ELIMINAR') return; await api('/api/me', { method: 'DELETE' }); auth.token = null; location.href = '/'; };
}
