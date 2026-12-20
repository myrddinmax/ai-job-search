import { catalog } from '../api.js';
import { esc, modal, $ } from '../ui.js';
import { thumbnail, mountViewer, exerciseDetailHtml } from '../viewer.js';

const GROUPS = ['todos', 'piernas', 'gluteos', 'pecho', 'espalda', 'hombros', 'brazos', 'core', 'cardio'];
let group = 'todos', q = '', onlyBody = false;

export async function render(v) {
  const cat = await catalog();
  v.innerHTML = `<div class="topbar"><div><h1>Biblioteca de ejercicios</h1><div class="sub">${cat.exercises.length} ejercicios con animación 3D: arrastrá para rotar, pausá o usá cámara lenta</div></div></div>
    <div class="row" style="margin-bottom:14px"><input class="input" id="q" placeholder="Buscar por nombre o músculo…" value="${esc(q)}" style="max-width:320px">
    <label class="chip"><input type="checkbox" id="bw" ${onlyBody ? 'checked' : ''}> Sin equipamiento</label></div>
    <div class="tabs">${GROUPS.map((g) => `<button class="chip ${g === group ? 'on' : ''}" data-g="${g}">${g === 'gluteos' ? 'glúteos' : g}</button>`).join('')}</div>
    <div class="grid" id="list"></div>`;
  const list = $('#list', v);
  const draw = () => {
    const n = (s) => s.normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase();
    const items = cat.exercises.filter((e) => (group === 'todos' || e.group === group) && (!onlyBody || !e.equipment.length) && (!q || n(e.name + ' ' + e.muscles.join(' ')).includes(n(q))));
    list.innerHTML = items.map((e) => `<div class="card ex-card" data-id="${e.id}" tabindex="0" role="button"><canvas></canvas><div class="body"><b>${esc(e.name)}</b><div class="small muted">${esc(e.muscles.slice(0, 3).join(' · '))}</div></div></div>`).join('') || '<div class="empty">Sin resultados</div>';
    list.querySelectorAll('.ex-card').forEach((el) => {
      const e = cat.exById[el.dataset.id];
      requestAnimationFrame(() => thumbnail(el.querySelector('canvas'), cat.motions[e.motion], e.props));
      const open = () => { const d = modal(exerciseDetailHtml(e)); mountViewer($('.vwr', d), cat.motions[e.motion], e.props); };
      el.onclick = open; el.onkeydown = (ev) => ev.key === 'Enter' && open();
    });
  };
  $('#q', v).oninput = (e) => { q = e.target.value; draw(); };
  $('#bw', v).onchange = (e) => { onlyBody = e.target.checked; draw(); };
  v.querySelectorAll('[data-g]').forEach((b) => (b.onclick = () => { group = b.dataset.g; v.querySelectorAll('[data-g]').forEach((x) => x.classList.toggle('on', x === b)); draw(); }));
  draw();
}
