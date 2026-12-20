import { api, records, todayStr, fmtDate, addDays, nowTime } from '../api.js';
import { esc, modal, toast, guard, ICON, $, macroRow, r1 } from '../ui.js';

const MEALS = [['desayuno', 'Desayuno'], ['almuerzo', 'Almuerzo'], ['merienda', 'Merienda'], ['cena', 'Cena'], ['snack', 'Snacks']];
let date = todayStr();

export async function render(v) {
  const [s, foods, water] = await Promise.all([api(`/api/summary?date=${date}`), records.list('food', { from: date, to: date }), records.list('water', { from: date, to: date })]);
  const t = s.targets, c = s.consumed;
  v.innerHTML = `<div class="topbar"><div><h1>Nutrición</h1><div class="row"><button class="btn ghost sm" id="prev">‹</button><span class="sub">${fmtDate(date)}</span><button class="btn ghost sm" id="next">›</button></div></div>
    <button class="btn" id="add">${ICON.plus} Registrar comida</button></div>
    <div class="grid-2"><div class="card"><div class="row spread"><h3>Total del día</h3><span class="big" style="font-size:26px">${c.kcal} <span class="small muted">/ ${t.kcal} kcal</span></span></div>
      ${macroRow('Proteína', '--c-protein', c.protein, t.protein)}${macroRow('Carbohidratos', '--c-carbs', c.carbs, t.carbs)}${macroRow('Grasas', '--c-fat', c.fat, t.fat)}${macroRow('Fibra', '--secondary', c.fiber, t.fiber)}
      ${s.estimatedShare ? `<p class="small muted">⚠️ ${s.estimatedShare}% de los registros son estimaciones (foto, descripción o tablas). Revisalos si buscás precisión.</p>` : ''}</div>
    <div class="card"><h3>Agua</h3><div class="row"><span class="big" style="color:var(--c-water)">${c.waterMl} ml</span><span class="muted">de ${t.waterMl} ml</span></div>
      <div class="bar" style="margin:12px 0"><i style="width:${Math.min(100, (c.waterMl / t.waterMl) * 100)}%;background:var(--c-water)"></i></div>
      <div class="row">${[200, 250, 500].map((ml) => `<button class="btn soft sm" data-w="${ml}">+${ml} ml</button>`).join('')}<input class="input" id="wml" type="number" placeholder="ml" style="width:90px"><button class="btn soft sm" id="wadd">Agregar</button></div>
      <p class="small muted">${water.map((w) => `${w.time || ''} ${w.ml} ml`).join(' · ')}</p></div></div>
    <div class="grid" style="margin-top:16px">${MEALS.map(([k, n]) => { const items = foods.filter((f) => (f.meal || 'snack') === k); const kcal = items.reduce((a, f) => a + (f.kcal || 0), 0);
      return `<div class="card"><div class="row spread"><h3>${n}</h3><span class="small muted">${kcal} kcal</span></div>
        ${items.length ? `<ul class="list">${items.map((f) => `<li><div><div>${esc(f.name)} ${f.estimated ? '<span class="badge">estimado</span>' : ''}</div><div class="small muted">${f.grams ? f.grams + ' g · ' : ''}${f.kcal} kcal · P ${r1(f.protein)} · C ${r1(f.carbs)} · G ${r1(f.fat)}</div></div>
          <div class="row" style="flex-wrap:nowrap"><button class="btn ghost sm" data-edit="${f.id}">Editar</button><button class="btn ghost sm" data-del="${f.id}" aria-label="Borrar">${ICON.trash}</button></div></li>`).join('')}</ul>` : '<p class="small muted">Sin registros</p>'}
        <button class="btn soft sm" data-addmeal="${k}">${ICON.plus} Agregar</button></div>`; }).join('')}</div>`;
  $('#prev', v).onclick = () => { date = addDays(date, -1); render(v); };
  $('#next', v).onclick = () => { date = addDays(date, 1); render(v); };
  $('#add', v).onclick = () => addFood(guessMeal(), () => render(v));
  v.querySelectorAll('[data-addmeal]').forEach((b) => (b.onclick = () => addFood(b.dataset.addmeal, () => render(v))));
  v.querySelectorAll('[data-w]').forEach((b) => (b.onclick = async () => { await records.put('water', { date, time: nowTime(), ml: Number(b.dataset.w) }); render(v); }));
  $('#wadd', v).onclick = async () => { const ml = Number($('#wml', v).value); if (ml > 0) { await records.put('water', { date, time: nowTime(), ml }); render(v); } };
  v.querySelectorAll('[data-del]').forEach((b) => (b.onclick = async () => { await records.del('food', b.dataset.del); toast('Eliminado'); render(v); }));
  v.querySelectorAll('[data-edit]').forEach((b) => (b.onclick = () => { const f = foods.find((x) => x.id === b.dataset.edit); review([f], f.meal, () => render(v), f.id); }));
}

const guessMeal = () => { const h = new Date().getHours(); return h < 10 ? 'desayuno' : h < 15 ? 'almuerzo' : h < 19 ? 'merienda' : 'cena'; };

function addFood(meal, done) {
  let mode = 'buscar';
  const d = modal('<div id="af"></div>');
  const draw = () => {
    $('#af', d).innerHTML = `<h2>Registrar comida</h2><div class="tabs">${[['buscar', 'Buscar'], ['texto', 'Describir'], ['foto', 'Foto (IA)'], ['codigo', 'Código de barras'], ['manual', 'Manual']].map(([k, n]) => `<button class="chip ${k === mode ? 'on' : ''}" data-m="${k}">${n}</button>`).join('')}</div><div id="pane"></div>`;
    d.querySelectorAll('[data-m]').forEach((b) => (b.onclick = () => { mode = b.dataset.m; draw(); }));
    const p = $('#pane', d);
    if (mode === 'buscar') {
      p.innerHTML = `<input class="input" id="fq" placeholder="Ej.: chipa, pollo, mandioca…" autofocus><ul class="list" id="fr"></ul>`;
      let tm;
      $('#fq', p).oninput = (e) => { clearTimeout(tm); tm = setTimeout(async () => {
        const { results } = await api(`/api/foods/search?q=${encodeURIComponent(e.target.value)}`);
        $('#fr', p).innerHTML = results.map((f, i) => `<li><div>${esc(f.name)} ${f.paraguay ? '🇵🇾' : ''}<div class="small muted">${f.per100.kcal} kcal/100 g · ${esc(f.portion.name)} = ${f.portion.grams} g</div></div><button class="btn soft sm" data-i="${i}">Elegir</button></li>`).join('');
        $('#fr', p).querySelectorAll('[data-i]').forEach((b) => (b.onclick = () => { const f = results[b.dataset.i]; d.close(); review([fromPer100(f.name, f.per100, f.portion.grams, 'base')], meal, done); }));
      }, 200); };
    } else if (mode === 'texto') {
      p.innerHTML = `<textarea class="input" id="ft" rows="3" placeholder="Ej.: 2 huevos revueltos, una chipa y un cocido con leche"></textarea><button class="btn" id="go" style="margin-top:10px">Analizar</button><p class="small muted">Con IA configurada se estiman porciones; sin IA se usa la base local.</p>`;
      $('#go', p).onclick = async () => {
        const r = await guard(() => api('/api/ai/food-text', { method: 'POST', body: { text: $('#ft', p).value } }));
        if (!r.items.length) return toast('No reconocí alimentos. Probá con otras palabras.');
        d.close(); review(r.items.map((i) => ({ ...i, source: r.source })), meal, done, null, r.notes);
      };
    } else if (mode === 'foto') {
      p.innerHTML = `<input type="file" accept="image/*" capture="environment" id="ff" class="input"><p class="small muted">La foto se envía al proveedor de IA configurado para estimar alimentos y porciones. Vas a poder corregir todo antes de guardar.</p><div id="st"></div>`;
      $('#ff', p).onchange = async (e) => {
        const file = e.target.files[0]; if (!file) return;
        $('#st', p).innerHTML = '<p>Analizando… 🔍</p>';
        try {
          const image = await resizeImage(file);
          const r = await api('/api/ai/food-photo', { method: 'POST', body: { image } });
          d.close(); review(r.items.map((i) => ({ ...i, source: 'foto_ia' })), meal, done, null, r.notes);
        } catch (err) { $('#st', p).innerHTML = `<p class="small" style="color:var(--danger)">${esc(err.message)}</p>`; }
      };
    } else if (mode === 'codigo') {
      p.innerHTML = `<div class="row"><input class="input" id="bc" inputmode="numeric" placeholder="Ej.: 7840118000108" style="max-width:260px"><button class="btn" id="go">Buscar</button></div><p class="small muted">Datos de Open Food Facts. En la app Android podés escanear con la cámara.</p>`;
      $('#go', p).onclick = async () => {
        const r = await guard(() => api(`/api/foods/barcode/${$('#bc', p).value}`));
        if (!r.found) return toast(r.error || 'Producto no encontrado en Open Food Facts');
        d.close(); review([{ ...fromPer100(r.name, r.per100, r.servingGrams || 100, 'codigo_barras'), estimated: false, barcode: r.barcode }], meal, done);
      };
    } else {
      p.innerHTML = '<button class="btn" id="go">Cargar valores manualmente</button>';
      $('#go', p).onclick = () => { d.close(); review([{ name: '', grams: 100, kcal: 0, protein: 0, carbs: 0, fat: 0, fiber: 0, source: 'manual', estimated: false }], meal, done); };
    }
  };
  draw();
}

function fromPer100(name, per100, grams, source) {
  const k = grams / 100;
  return { name, grams, per100, kcal: Math.round(per100.kcal * k), protein: r1(per100.protein * k), carbs: r1(per100.carbs * k), fat: r1(per100.fat * k), fiber: r1((per100.fiber || 0) * k), source, estimated: source !== 'codigo_barras' };
}

function review(items, meal, done, editId, notes) {
  items = items.map((i) => ({ ...i }));
  const d = modal('<div id="rv"></div>');
  const fields = ['grams', 'kcal', 'protein', 'carbs', 'fat', 'fiber'];
  const labels = { grams: 'Gramos', kcal: 'kcal', protein: 'Prot. g', carbs: 'Carb. g', fat: 'Grasa g', fiber: 'Fibra g' };
  const draw = () => {
    $('#rv', d).innerHTML = `<h2>Revisá antes de guardar</h2>${notes ? `<p class="small muted">${esc(notes)}</p>` : ''}
      ${items.map((it, i) => `<div class="card" style="box-shadow:none;margin-bottom:10px"><div class="row spread"><input class="input" data-n="${i}" value="${esc(it.name)}" placeholder="Alimento" style="max-width:340px">
        <span>${it.estimated ? '<span class="badge">estimado</span>' : '<span class="badge ok">verificado</span>'} ${it.confidence ? `<span class="small muted">confianza ${esc(it.confidence)}</span>` : ''} <button class="btn ghost sm" data-x="${i}">✕</button></span></div>
        <div class="form-grid" style="grid-template-columns:repeat(6,1fr);margin-top:8px">${fields.map((f) => `<label class="f">${labels[f]}<input type="number" step="0.1" min="0" data-i="${i}" data-f="${f}" value="${it[f] ?? 0}"></label>`).join('')}</div></div>`).join('')}
      <div class="row spread"><label class="f">Comida<select id="ml" class="input">${MEALS.map(([k, n]) => `<option value="${k}" ${k === meal ? 'selected' : ''}>${n}</option>`).join('')}</select></label>
      <div class="row"><button class="btn ghost" id="cn">Cancelar</button><button class="btn" id="sv">Guardar ${items.length > 1 ? items.length + ' alimentos' : ''}</button></div></div>`;
    d.querySelectorAll('[data-n]').forEach((i) => (i.oninput = () => (items[i.dataset.n].name = i.value)));
    d.querySelectorAll('[data-x]').forEach((b) => (b.onclick = () => { items.splice(b.dataset.x, 1); draw(); }));
    d.querySelectorAll('[data-f]').forEach((inp) => (inp.onchange = () => {
      const it = items[inp.dataset.i], f = inp.dataset.f, val = Number(inp.value);
      if (f === 'grams' && it.grams > 0) {
        // Escalar nutrientes proporcionalmente al cambiar la porción
        const k = val / it.grams;
        for (const x of ['kcal', 'protein', 'carbs', 'fat', 'fiber']) it[x] = x === 'kcal' ? Math.round(it[x] * k) : r1(it[x] * k);
      }
      it[f] = val; draw();
    }));
    $('#cn', d).onclick = () => d.close();
    $('#sv', d).onclick = async () => {
      const m = $('#ml', d).value;
      for (const it of items) {
        if (!it.name) return toast('Poné un nombre a cada alimento');
        const { per100, confidence, ...rest } = it;
        await records.put('food', { ...rest, date, time: it.time || nowTime(), meal: m, source: it.source || 'manual', estimated: !!it.estimated }, editId || undefined);
      }
      toast('Guardado ✓'); d.close(); done();
    };
  };
  draw();
}

/** Reduce la imagen a ≤1024 px y JPEG 0.8 antes de enviarla. */
export function resizeImage(file, max = 1024) {
  return new Promise((res, rej) => {
    const img = new Image();
    img.onload = () => {
      const k = Math.min(1, max / Math.max(img.width, img.height));
      const c = document.createElement('canvas');
      c.width = Math.round(img.width * k); c.height = Math.round(img.height * k);
      c.getContext('2d').drawImage(img, 0, 0, c.width, c.height);
      res(c.toDataURL('image/jpeg', 0.8));
    };
    img.onerror = () => rej(new Error('No se pudo leer la imagen'));
    img.src = URL.createObjectURL(file);
  });
}
