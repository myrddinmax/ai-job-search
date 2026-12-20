import { api, records, catalog, todayStr, fmtDate, addDays } from '../api.js';
import { esc, modal, toast, guard, ICON, $ } from '../ui.js';

let tab = 'rutinas', month = todayStr().slice(0, 7);

export async function render(v) {
  const [cat, routines] = await Promise.all([catalog(), records.list('routine')]);
  v.innerHTML = `<div class="topbar"><div><h1>Entrenamiento</h1><div class="sub">Rutinas, calendario e historial</div></div>
    <div class="row"><button class="btn" id="gen">${ICON.plus} Generar plan con mi perfil</button><button class="btn ghost" id="new">Nueva rutina</button></div></div>
    <div class="tabs">${['rutinas', 'calendario', 'historial'].map((t) => `<button class="chip ${t === tab ? 'on' : ''}" data-tab="${t}">${t[0].toUpperCase() + t.slice(1)}</button>`).join('')}</div>
    <div id="tabc"></div>`;
  v.querySelectorAll('[data-tab]').forEach((b) => (b.onclick = () => { tab = b.dataset.tab; render(v); }));
  $('#gen', v).onclick = async () => {
    const r = await guard(() => api('/api/plan/generate', { method: 'POST', body: {} }));
    editRoutine({ ...r, active: true }, cat, () => render(v));
  };
  $('#new', v).onclick = () => editRoutine({ name: 'Mi rutina', days: [{ name: 'Día 1', exercises: [] }], active: true, source: 'manual' }, cat, () => render(v));
  const c = $('#tabc', v);
  if (tab === 'rutinas') renderRoutines(c, routines, cat, () => render(v));
  if (tab === 'calendario') await renderCalendar(c, routines, () => render(v));
  if (tab === 'historial') await renderHistory(c, cat);
}

function renderRoutines(c, routines, cat, refresh) {
  if (!routines.length) { c.innerHTML = `<div class="card empty">Todavía no tenés rutinas. Generá un plan personalizado o creá una desde cero.</div>`; return; }
  c.innerHTML = `<div class="grid">${routines.map((r) => `<div class="card"><div class="row spread"><h3>${esc(r.name)}</h3>${r.active ? '<span class="badge ok">Activa</span>' : ''}</div>
    <p class="small muted">${r.days.length} días · origen: ${esc(r.source || 'manual')}</p>
    ${r.days.map((d) => `<p class="small"><b>${esc(d.name)}</b><br>${d.exercises.map((e) => `${esc(e.name || cat.exById[e.exerciseId]?.name || e.exerciseId)} ${e.sets}×${e.reps}`).join(' · ')}</p>`).join('')}
    <div class="row"><button class="btn soft sm" data-edit="${r.id}">Editar</button><button class="btn ghost sm" data-del="${r.id}">${ICON.trash}</button></div></div>`).join('')}</div>`;
  c.querySelectorAll('[data-edit]').forEach((b) => (b.onclick = () => editRoutine(routines.find((r) => r.id === b.dataset.edit), cat, refresh)));
  c.querySelectorAll('[data-del]').forEach((b) => (b.onclick = async () => { if (confirm('¿Eliminar esta rutina?')) { await records.del('routine', b.dataset.del); refresh(); } }));
}

export function editRoutine(routine, cat, onSaved) {
  const r = structuredClone(routine);
  const opts = (sel) => cat.exercises.map((e) => `<option value="${e.id}" ${e.id === sel ? 'selected' : ''}>${esc(e.name)}</option>`).join('');
  const d = modal('<div id="ed"></div>');
  const draw = () => {
    $('#ed', d).innerHTML = `<h2>Editar rutina</h2><div class="form-grid"><label class="f">Nombre<input id="rn" value="${esc(r.name)}"></label>
      <label class="f" style="align-self:end"><input type="checkbox" id="ra" ${r.active ? 'checked' : ''} style="width:auto;display:inline"> Rutina activa</label></div>
      ${r.notes ? `<p class="small muted">${esc(r.notes)}</p>` : ''}
      ${r.days.map((day, di) => `<div class="card" style="margin-top:12px;box-shadow:none"><div class="row spread"><input class="input" data-dn="${di}" value="${esc(day.name)}" style="max-width:260px"><button class="btn ghost sm" data-rmday="${di}">Quitar día</button></div>
        <table class="t"><thead><tr><th>Ejercicio</th><th class="n">Series</th><th class="n">Reps/seg</th><th class="n">Desc. (s)</th><th></th></tr></thead><tbody>
        ${day.exercises.map((e, ei) => `<tr><td><select class="input" data-ex="${di}.${ei}">${opts(e.exerciseId)}</select></td>
          <td class="n"><input class="input" type="number" min="1" max="10" data-f="sets" data-i="${di}.${ei}" value="${e.sets}" style="width:70px"></td>
          <td class="n"><input class="input" type="number" min="1" max="300" data-f="reps" data-i="${di}.${ei}" value="${e.reps}" style="width:80px"></td>
          <td class="n"><input class="input" type="number" min="0" max="600" data-f="rest" data-i="${di}.${ei}" value="${e.rest ?? 90}" style="width:80px"></td>
          <td><button class="btn ghost sm" data-rm="${di}.${ei}" aria-label="Quitar">✕</button></td></tr>`).join('')}
        </tbody></table><button class="btn soft sm" data-add="${di}" style="margin-top:8px">${ICON.plus} Ejercicio</button></div>`).join('')}
      <div class="row spread" style="margin-top:16px"><button class="btn ghost" id="addday">${ICON.plus} Día</button><div class="row"><button class="btn ghost" id="cancel">Cancelar</button><button class="btn" id="save">Guardar</button></div></div>`;
    const at = (s) => s.split('.').map(Number);
    $('#rn', d).oninput = (e) => (r.name = e.target.value);
    $('#ra', d).onchange = (e) => (r.active = e.target.checked);
    d.querySelectorAll('[data-dn]').forEach((i) => (i.oninput = () => (r.days[i.dataset.dn].name = i.value)));
    d.querySelectorAll('[data-ex]').forEach((s) => (s.onchange = () => { const [a, b] = at(s.dataset.ex); const ex = cat.exById[s.value]; Object.assign(r.days[a].exercises[b], { exerciseId: ex.id, name: ex.name, unit: ex.kind === 'time' ? 'segundos' : 'reps' }); }));
    d.querySelectorAll('[data-f]').forEach((i) => (i.oninput = () => { const [a, b] = at(i.dataset.i); r.days[a].exercises[b][i.dataset.f] = Number(i.value); }));
    d.querySelectorAll('[data-rm]').forEach((b) => (b.onclick = () => { const [a, x] = at(b.dataset.rm); r.days[a].exercises.splice(x, 1); draw(); }));
    d.querySelectorAll('[data-rmday]').forEach((b) => (b.onclick = () => { r.days.splice(Number(b.dataset.rmday), 1); draw(); }));
    d.querySelectorAll('[data-add]').forEach((b) => (b.onclick = () => { const ex = cat.exercises[0]; r.days[b.dataset.add].exercises.push({ exerciseId: ex.id, name: ex.name, sets: ex.defaults.sets, reps: ex.defaults.reps, rest: ex.defaults.rest, unit: 'reps' }); draw(); }));
    $('#addday', d).onclick = () => { r.days.push({ name: `Día ${r.days.length + 1}`, exercises: [] }); draw(); };
    $('#cancel', d).onclick = () => d.close();
    $('#save', d).onclick = async () => {
      if (r.active) for (const o of await records.list('routine')) if (o.id !== r.id && o.active) await records.put('routine', { ...o, active: false }, o.id);
      await guard(() => records.put('routine', { ...r, createdAt: r.createdAt || Date.now() }, r.id), 'Rutina guardada');
      d.close(); onSaved?.();
    };
  };
  draw();
}

async function renderCalendar(c, routines, refresh) {
  const first = month + '-01';
  const start = addDays(first, -((new Date(first + 'T12:00:00').getDay() + 6) % 7));
  const end = addDays(start, 41);
  const [plans, workouts] = await Promise.all([records.list('plan', { from: start, to: end }), records.list('workout', { from: start, to: end })]);
  const today = todayStr();
  const cells = Array.from({ length: 42 }, (_, i) => addDays(start, i));
  c.innerHTML = `<div class="card"><div class="row spread"><button class="btn ghost sm" id="pm">‹</button><h2 style="margin:0">${fmtDate(first, { month: 'long', year: 'numeric' })}</h2><button class="btn ghost sm" id="nm">›</button></div>
    <div class="cal" style="margin-top:14px">${['Lun', 'Mar', 'Mié', 'Jue', 'Vie', 'Sáb', 'Dom'].map((d) => `<div class="h">${d}</div>`).join('')}
    ${cells.map((d) => `<div class="d ${d.slice(0, 7) !== month ? 'out' : ''} ${d === today ? 'today' : ''}" data-d="${d}"><span class="n">${Number(d.slice(8))}</span>
      ${workouts.filter((w) => w.date === d).map((w) => `<span class="tag done">✓ ${esc(w.name)}</span>`).join('')}
      ${plans.filter((p) => p.date === d).map((p) => `<span class="tag ${p.done ? 'done' : ''}">${esc(p.name)}</span>`).join('')}</div>`).join('')}</div>
    <p class="small muted">Tocá un día para agendar un entrenamiento.</p></div>`;
  const shift = (n) => { const [y, m] = month.split('-').map(Number); const d = new Date(y, m - 1 + n, 1); month = `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}`; refresh(); };
  $('#pm', c).onclick = () => shift(-1); $('#nm', c).onclick = () => shift(1);
  c.querySelectorAll('[data-d]').forEach((cell) => (cell.onclick = () => {
    const date = cell.dataset.d;
    const existing = plans.filter((p) => p.date === date);
    if (!routines.length) return toast('Primero creá una rutina');
    const d = modal(`<h2>${fmtDate(date)}</h2>
      ${existing.map((p) => `<div class="row spread"><span>${esc(p.name)}</span><button class="btn ghost sm" data-rp="${p.id}">Quitar</button></div>`).join('')}
      <label class="f">Agendar<select id="sel" class="input">${routines.flatMap((r) => r.days.map((day, i) => `<option value="${r.id}|${i}">${esc(r.name)} — ${esc(day.name)}</option>`)).join('')}</select></label>
      <label class="f"><input type="checkbox" id="weekly" style="width:auto;display:inline"> Repetir semanalmente (8 semanas)</label>
      <div class="row" style="margin-top:14px"><button class="btn" id="ok">Agendar</button></div>`);
    d.querySelectorAll('[data-rp]').forEach((b) => (b.onclick = async () => { await records.del('plan', b.dataset.rp); d.close(); refresh(); }));
    $('#ok', d).onclick = async () => {
      const [rid, di] = $('#sel', d).value.split('|');
      const r = routines.find((x) => x.id === rid);
      const n = $('#weekly', d).checked ? 8 : 1;
      for (let i = 0; i < n; i++) await records.put('plan', { date: addDays(date, i * 7), routineId: rid, dayIndex: Number(di), name: r.days[di].name, done: false });
      d.close(); toast('Agendado'); refresh();
    };
  }));
}

async function renderHistory(c, cat) {
  const ws = (await records.list('workout', { from: addDays(todayStr(), -180) })).reverse();
  if (!ws.length) { c.innerHTML = '<div class="card empty">Aún no registraste entrenamientos. Registralos desde la app Android o desde el coach.</div>'; return; }
  c.innerHTML = `<div class="card"><table class="t"><thead><tr><th>Fecha</th><th>Sesión</th><th class="n">Ejercicios</th><th class="n">Series</th><th class="n">Volumen (kg)</th><th class="n">Duración</th></tr></thead><tbody>
    ${ws.map((w) => { const sets = (w.exercises || []).flatMap((e) => e.sets || []).filter((s) => s.done !== false); const vol = sets.reduce((a, s) => a + (s.reps || 0) * (s.weightKg || 0), 0);
      return `<tr data-w="${w.id}" style="cursor:pointer"><td>${fmtDate(w.date, { day: 'numeric', month: 'short' })}</td><td>${esc(w.name)} ${w.status !== 'completado' ? `<span class="badge">${esc(w.status)}</span>` : ''}</td><td class="n">${(w.exercises || []).length}</td><td class="n">${sets.length}</td><td class="n">${Math.round(vol)}</td><td class="n">${Math.round((w.durationSec || 0) / 60)} min</td></tr>`; }).join('')}
  </tbody></table></div>`;
  c.querySelectorAll('[data-w]').forEach((tr) => (tr.onclick = () => {
    const w = ws.find((x) => x.id === tr.dataset.w);
    modal(`<h2>${esc(w.name)}</h2><p class="muted">${fmtDate(w.date)}</p>${(w.exercises || []).map((e) => `<h3>${esc(e.name || cat.exById[e.exerciseId]?.name)}</h3><p class="small">${(e.sets || []).map((s, i) => `Serie ${i + 1}: ${s.reps} × ${s.weightKg || 0} kg${s.done === false ? ' (no completada)' : ''}`).join('<br>')}</p>`).join('')}${w.notes ? `<p>${esc(w.notes)}</p>` : ''}`);
  }));
}
