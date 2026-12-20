import { api, records, tool, catalog, todayStr, fmtDate, nowTime } from '../api.js';
import { esc, ring, macroRow, r1, toast, ICON } from '../ui.js';
import { state } from '../app.js';

export async function render(v) {
  const [s, cat, routines] = await Promise.all([api('/api/summary'), catalog(), records.list('routine')]);
  const name = state.me?.profile?.name || state.me?.user?.name || '';
  const hour = new Date().getHours();
  const hello = hour < 12 ? 'Buen día' : hour < 19 ? 'Buenas tardes' : 'Buenas noches';
  const t = s.targets, c = s.consumed;
  const plan = s.planned[0];
  const routine = routines.find((r) => r.id === plan?.routineId) || routines.find((r) => r.active);
  const day = plan ? routine?.days?.[plan.dayIndex] : routine?.days?.[new Date().getDay() % (routine?.days?.length || 1)];
  v.innerHTML = `
  <div class="topbar"><div><h1>${hello}${name ? ', ' + esc(name.split(' ')[0]) : ''} 🌸</h1><div class="sub">${fmtDate(s.date)}</div></div>
    <a class="btn" href="/coach" data-link>${ICON.coach} Hablar con Anahí</a></div>
  <div class="grid">
    <div class="card"><h3>Calorías</h3><div class="row" style="gap:20px">
      <div class="ring">${ring(c.kcal, t.kcal)}<div class="lbl"><b>${c.kcal}</b><span class="small muted">de ${t.kcal} kcal</span></div></div>
      <div class="small"><div>Restan <b>${Math.max(0, s.remaining.kcal)}</b> kcal</div><div class="muted">Metabolismo basal ≈ ${t.bmr}</div>${s.estimatedShare ? `<div class="muted">${s.estimatedShare}% estimado</div>` : ''}</div></div></div>
    <div class="card"><h3>Macronutrientes</h3>
      ${macroRow('Proteína', '--c-protein', c.protein, t.protein)}${macroRow('Carbohidratos', '--c-carbs', c.carbs, t.carbs)}${macroRow('Grasas', '--c-fat', c.fat, t.fat)}${macroRow('Fibra', '--secondary', c.fiber, t.fiber)}
      <a class="small" href="/nutricion" data-link>Registrar comida →</a></div>
    <div class="card"><h3>Hidratación</h3><div class="row"><div class="big" style="color:var(--c-water)">${r1(c.waterMl / 1000)} L</div><span class="muted">de ${r1(t.waterMl / 1000)} L</span></div>
      <div class="bar" style="margin:12px 0"><i style="width:${Math.min(100, (c.waterMl / t.waterMl) * 100)}%;background:var(--c-water)"></i></div>
      <div class="row">${[250, 500, 750].map((ml) => `<button class="btn soft sm" data-water="${ml}">${ICON.drop} +${ml} ml</button>`).join('')}</div></div>
    <div class="card tint"><h3>Entrenamiento de hoy</h3>
      ${s.workouts.length ? s.workouts.map((w) => `<p>✅ ${esc(w.name)} · ${w.durationMin} min</p>`).join('') : day ? `<p class="big" style="font-size:24px">${esc(day.name)}</p><p class="small">${day.exercises.slice(0, 4).map((e) => esc(e.name || cat.exById[e.exerciseId]?.name)).join(' · ')}${day.exercises.length > 4 ? '…' : ''}</p><p class="small">Iniciá la sesión desde la app Android para registrar series y descansos.</p>` : `<p>No tenés una rutina activa.</p><a class="btn" href="/entrenamiento" data-link>Crear mi plan</a>`}
    </div>
    <div class="card"><h3>Disposición</h3><div class="row"><div class="big">${s.readiness.score}</div><span class="badge ${s.readiness.level === 'baja' ? '' : 'ok'}">${s.readiness.level}</span></div>
      <p class="small">${esc(s.readiness.recommendation)}</p>
      <div class="row small muted">${s.sleep ? `Sueño ${s.sleep.hours} h` : '<button class="btn soft sm" id="logSleep">Registrar sueño</button>'} ${s.mood ? `· Energía ${s.mood.energy ?? '–'}/5` : '<button class="btn soft sm" id="logMood">¿Cómo te sentís?</button>'}</div></div>
    <div class="card sage"><h3>Recomendaciones</h3><ul class="small" style="padding-left:18px;margin:0">${recommendations(s, cat).map((r) => `<li style="margin:6px 0">${r}</li>`).join('')}</ul></div>
  </div>`;
  v.querySelectorAll('[data-water]').forEach((b) => (b.onclick = async () => {
    await records.put('water', { date: todayStr(), time: nowTime(), ml: Number(b.dataset.water) });
    toast(`💧 +${b.dataset.water} ml`); render(v);
  }));
  v.querySelector('#logSleep')?.addEventListener('click', async () => {
    const h = prompt('¿Cuántas horas dormiste anoche?'); if (!h) return;
    await tool('log_sleep', { hours: Number(h.replace(',', '.')) }); render(v);
  });
  v.querySelector('#logMood')?.addEventListener('click', async () => {
    const e = prompt('Energía de 1 (muy baja) a 5 (excelente)'); if (!e) return;
    await tool('log_mood', { energy: Math.max(1, Math.min(5, Number(e))) }); render(v);
  });
}

export function recommendations(s, cat) {
  const out = [], rem = s.remaining;
  if (rem.protein > 20) {
    const best = cat.foods.filter((f) => f.per100.protein >= 12 && f.category !== 'suplementos').sort((a, b) => b.per100.protein / b.per100.kcal - a.per100.protein / a.per100.kcal).slice(0, 3);
    out.push(`Te faltan <b>${Math.round(rem.protein)} g de proteína</b>. Opciones: ${best.map((f) => `${esc(f.name.toLowerCase())} (${f.portion.name}: ${Math.round((f.per100.protein * f.portion.grams) / 100)} g)`).join(', ')}.`);
  }
  if (rem.waterMl > 500) out.push(`Tomá agua: faltan <b>${r1(rem.waterMl / 1000)} L</b> para tu meta. Un vaso cada hora te deja cerca.`);
  if (rem.kcal < -200) out.push('Superaste tu meta calórica de hoy. Está bien: priorizá verduras y proteína en lo que queda del día, sin compensar con ayunos.');
  if (s.sleep && s.sleep.hours < 6) out.push('Dormiste poco: hoy priorizá técnica y movilidad. Intentá acostarte 30 min antes.');
  if (!s.workouts.length && s.readiness.level !== 'baja') out.push('Buen día para moverte: aunque sean 20 minutos, la constancia suma.');
  if (!out.length) out.push('¡Vas muy bien hoy! Seguí así. 🌿');
  return out;
}
