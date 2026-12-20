import { api, records, todayStr, addDays, fmtDate, tool } from '../api.js';
import { esc, modal, toast, $, r1, ICON } from '../ui.js';
import { chart } from '../charts.js';

let days = 30;

export async function render(v) {
  const to = todayStr(), from = addDays(to, -(days - 1));
  const [s, foods, water, body, sleep, report, me] = await Promise.all([
    api('/api/summary'), records.list('food', { from, to }), records.list('water', { from, to }), records.list('body', { from: addDays(to, -365), to }),
    records.list('sleep', { from, to }), api(`/api/report?weeks=${days > 30 ? 8 : 4}`), api('/api/me'),
  ]);
  const dates = Array.from({ length: days }, (_, i) => addDays(from, i));
  const lbl = (d) => fmtDate(d, { day: 'numeric', month: 'numeric' });
  const full = (d) => fmtDate(d, { weekday: 'short', day: 'numeric', month: 'short' });
  const per = (arr, k) => dates.map((d) => { const x = arr.filter((r) => r.date === d); return { x: lbl(d), full: full(d), y: x.length ? Math.round(x.reduce((a, r) => a + (Number(r[k]) || 0), 0)) : null }; });
  const weights = body.filter((b) => b.weightKg && b.date >= from).map((b) => ({ x: lbl(b.date), full: full(b.date), y: Number(b.weightKg) }));
  const lastW = body.filter((b) => b.weightKg).pop();
  const h = me.profile.heightCm;
  v.innerHTML = `<div class="topbar"><div><h1>Progreso</h1><div class="sub">Tu evolución en datos reales</div></div>
    <div class="row">${[7, 30, 90].map((d) => `<button class="chip ${d === days ? 'on' : ''}" data-d="${d}">${d} días</button>`).join('')}<button class="btn" id="addb">${ICON.plus} Peso y medidas</button></div></div>
    <div class="grid" style="margin-bottom:16px">
      <div class="card"><h3>Peso actual</h3><div class="big">${lastW ? lastW.weightKg + ' kg' : '—'}</div><p class="small muted">${lastW ? fmtDate(lastW.date) : 'Registrá tu peso'}</p></div>
      <div class="card"><h3>IMC</h3><div class="big">${s.bmi ? s.bmi.value : '—'}</div><p class="small muted">${s.bmi ? esc(s.bmi.category) + '. ' + esc(s.bmi.note) : 'Completá altura y peso en Ajustes'}</p></div>
      <div class="card"><h3>Cambio de peso</h3><div class="big">${report.weightChangeKg != null ? (report.weightChangeKg > 0 ? '+' : '') + report.weightChangeKg + ' kg' : '—'}</div><p class="small muted">Promedios semanales, ${report.weeks.length} semanas</p></div>
    </div>
    <div class="grid-2">
      <div class="card"><h3>Peso (kg)</h3><div id="cw"></div></div>
      <div class="card"><h3>Calorías por día</h3><div id="ck"></div></div>
      <div class="card"><h3>Proteína por día (g)</h3><div id="cp"></div></div>
      <div class="card"><h3>Agua por día (ml)</h3><div id="ca"></div></div>
      <div class="card"><h3>Sueño (horas)</h3><div id="cs"></div></div>
      <div class="card"><h3>Medidas corporales</h3><div id="meas"></div></div>
    </div>
    <div class="card" style="margin-top:16px"><h3>Resumen semanal y cumplimiento</h3><div style="overflow-x:auto"><table class="t"><thead><tr><th>Semana</th><th class="n">Entrenos</th><th class="n">Series</th><th class="n">Volumen kg</th><th class="n">kcal/día</th><th class="n">Prot/día</th><th class="n">Días meta prot.</th><th class="n">Agua/día</th><th class="n">Sueño</th><th class="n">Peso</th></tr></thead><tbody>
    ${report.weeks.map((w) => `<tr><td>${esc(w.week)}</td><td class="n">${w.workouts}${report.targets.workoutsPerWeek ? '/' + report.targets.workoutsPerWeek : ''}</td><td class="n">${w.totalSets}</td><td class="n">${w.volumeKg}</td><td class="n">${w.avgKcal}</td><td class="n">${w.avgProtein} g</td><td class="n">${w.proteinTargetHitDays}/7</td><td class="n">${w.avgWaterMl}</td><td class="n">${w.avgSleepH ?? '—'}</td><td class="n">${w.weightAvgKg ?? '—'}</td></tr>`).join('')}
    </tbody></table></div><p class="small muted">${esc(report.note)}</p></div>`;
  chart($('#cw', v), { points: weights, kind: 'line', color: 'var(--primary)', unit: ' kg', name: 'Peso' });
  chart($('#ck', v), { points: per(foods, 'kcal'), color: 'var(--tertiary)', target: s.targets.kcal, unit: ' kcal', name: 'Calorías' });
  chart($('#cp', v), { points: per(foods, 'protein'), color: 'var(--c-protein)', target: s.targets.protein, unit: ' g', name: 'Proteína' });
  chart($('#ca', v), { points: per(water, 'ml'), color: 'var(--c-water)', target: s.targets.waterMl, unit: ' ml', name: 'Agua' });
  chart($('#cs', v), { points: dates.map((d) => ({ x: lbl(d), full: full(d), y: sleep.find((x) => x.date === d)?.hours ?? null })), color: 'var(--secondary)', target: 8, targetLabel: 'Ideal', unit: ' h', name: 'Sueño' });
  const m = body.filter((b) => b.waistCm || b.hipCm || b.chestCm || b.armCm || b.thighCm || b.bodyFatPct).reverse().slice(0, 8);
  $('#meas', v).innerHTML = m.length ? `<table class="t"><thead><tr><th>Fecha</th><th class="n">Cintura</th><th class="n">Cadera</th><th class="n">Pecho</th><th class="n">Brazo</th><th class="n">Muslo</th><th class="n">% grasa</th></tr></thead><tbody>${m.map((b) => `<tr><td>${fmtDate(b.date, { day: 'numeric', month: 'short' })}</td>${['waistCm', 'hipCm', 'chestCm', 'armCm', 'thighCm', 'bodyFatPct'].map((k) => `<td class="n">${b[k] ?? '—'}</td>`).join('')}</tr>`).join('')}</tbody></table>` : '<p class="small muted">Sin medidas aún. Las fotos de progreso se guardan sólo en tu teléfono (app Android).</p>';
  v.querySelectorAll('[data-d]').forEach((b) => (b.onclick = () => { days = Number(b.dataset.d); render(v); }));
  $('#addb', v).onclick = () => {
    const d = modal(`<h2>Peso y medidas</h2><form id="bf" class="form-grid"><label class="f">Fecha<input name="date" type="date" value="${todayStr()}"></label>
      ${[['weightKg', 'Peso (kg)'], ['bodyFatPct', '% grasa'], ['waistCm', 'Cintura (cm)'], ['hipCm', 'Cadera (cm)'], ['chestCm', 'Pecho (cm)'], ['armCm', 'Brazo (cm)'], ['thighCm', 'Muslo (cm)']].map(([k, n]) => `<label class="f">${n}<input name="${k}" type="number" step="0.1" min="0"></label>`).join('')}
      <label class="f">Horas de sueño (hoy)<input name="sleep" type="number" step="0.5" min="0" max="16"></label>
      <div style="grid-column:1/-1" class="row"><button class="btn">Guardar</button></div></form>`);
    $('#bf', d).onsubmit = async (e) => {
      e.preventDefault();
      const f = Object.fromEntries([...new FormData(e.target)].filter(([, val]) => val !== ''));
      const { date, sleep: sh, ...rest } = f;
      const data = Object.fromEntries(Object.entries(rest).map(([k, val]) => [k, Number(val)]));
      if (Object.keys(data).length) await tool('log_body', { ...data, date });
      if (sh) await tool('log_sleep', { hours: Number(sh), date });
      toast('Guardado ✓'); d.close(); render(v);
    };
  };
}
