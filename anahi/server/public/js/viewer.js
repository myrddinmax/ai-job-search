// Visor 3D interactivo: rotación por arrastre, pausa, cámara lenta y vistas predefinidas.
import { motionPoints, draw, makeCamera, frameMotion, THEMES } from './mannequin.js';
import { ICON, esc } from './ui.js';

const isDark = () => document.documentElement.dataset.theme === 'dark';

export function thumbnail(canvas, motion, props = [], phase = 0.5) {
  const dpr = window.devicePixelRatio || 1;
  const w = canvas.clientWidth || 320, h = canvas.clientHeight || 240;
  canvas.width = w * dpr; canvas.height = h * dpr;
  const ctx = canvas.getContext('2d'); ctx.scale(dpr, dpr);
  const f = frameMotion(motion);
  draw(ctx, w, h, motionPoints(motion, phase).points, makeCamera(35, 10, f.dist * 0.95, f.target), { theme: isDark() ? THEMES.dark : THEMES.light, props });
}

export function mountViewer(el, motion, props = []) {
  const reduce = matchMedia('(prefers-reduced-motion: reduce)').matches;
  el.className = 'viewer';
  el.innerHTML = `<canvas aria-label="Animación 3D del ejercicio. Arrastrá para rotar."></canvas>
    <div class="phase"><b class="pl"></b> · <span class="br muted"></span></div>
    <div class="hud">
      <button class="chip pp" aria-label="Pausar o reanudar">${reduce ? ICON.play : ICON.pause}</button>
      ${[0.25, 0.5, 1].map((s) => `<button class="chip sp ${s === 1 ? 'on' : ''}" data-s="${s}">${s}×</button>`).join('')}
      ${[['Frente', 0], ['Perfil', 90], ['Atrás', 180], ['3/4', 35], ['Arriba', -1]].map(([n, y]) => `<button class="chip vw" data-y="${y}">${n}</button>`).join('')}
    </div>`;
  const canvas = el.querySelector('canvas');
  const f = frameMotion(motion);
  const cam = makeCamera(35, 12, f.dist * 0.85, f.target);
  let speed = 1, playing = !reduce, phase = 0.001, last = performance.now(), raf, drag = null, targetYaw = null;
  const resize = () => {
    const dpr = window.devicePixelRatio || 1;
    canvas.width = canvas.clientWidth * dpr; canvas.height = canvas.clientHeight * dpr;
  };
  resize();
  const ro = new ResizeObserver(resize); ro.observe(canvas);
  const frame = (t) => {
    const dt = Math.min(0.05, (t - last) / 1000); last = t;
    if (playing) phase = (phase + (dt * speed) / motion.duration) % 1;
    if (targetYaw != null) { cam.yaw += (targetYaw - cam.yaw) * 0.15; if (Math.abs(targetYaw - cam.yaw) < 0.002) targetYaw = null; }
    const ctx = canvas.getContext('2d');
    const dpr = window.devicePixelRatio || 1;
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    const { points, frame: fr } = motionPoints(motion, phase);
    draw(ctx, canvas.clientWidth, canvas.clientHeight, points, cam, { theme: isDark() ? THEMES.dark : THEMES.light, props });
    el.querySelector('.pl').textContent = fr.label; el.querySelector('.br').textContent = fr.breath;
    if (el.isConnected) raf = requestAnimationFrame(frame); else ro.disconnect();
  };
  raf = requestAnimationFrame(frame);
  canvas.addEventListener('pointerdown', (e) => { drag = { x: e.clientX, y: e.clientY, yaw: cam.yaw, elev: cam.elev }; canvas.setPointerCapture(e.pointerId); targetYaw = null; });
  canvas.addEventListener('pointermove', (e) => {
    if (!drag) return;
    cam.yaw = drag.yaw + (e.clientX - drag.x) * 0.01;
    cam.elev = Math.max(-0.2, Math.min(1.4, drag.elev + (e.clientY - drag.y) * 0.006));
  });
  canvas.addEventListener('pointerup', () => (drag = null));
  canvas.addEventListener('wheel', (e) => { e.preventDefault(); cam.dist = Math.max(1.6, Math.min(8, cam.dist * (1 + e.deltaY * 0.001))); }, { passive: false });
  el.querySelector('.pp').onclick = (e) => { playing = !playing; e.currentTarget.innerHTML = playing ? ICON.pause : ICON.play; };
  el.querySelectorAll('.sp').forEach((b) => (b.onclick = () => { speed = Number(b.dataset.s); el.querySelectorAll('.sp').forEach((x) => x.classList.toggle('on', x === b)); }));
  el.querySelectorAll('.vw').forEach((b) => (b.onclick = () => {
    const y = Number(b.dataset.y);
    if (y < 0) { cam.elev = 1.25; targetYaw = 0.6; } else { cam.elev = 0.2; targetYaw = (y * Math.PI) / 180; }
  }));
  return () => cancelAnimationFrame(raf);
}

export function exerciseDetailHtml(ex) {
  return `<div class="grid-2">
    <div class="vwr"></div>
    <div class="stack">
      <div><span class="badge">${esc(ex.group)}</span> <span class="badge ok">Nivel ${ex.level}</span></div>
      <h2>${esc(ex.name)}</h2>
      <p class="muted small">Músculos: ${esc(ex.muscles.join(', '))}<br>Equipamiento: ${ex.equipment.length ? esc(ex.equipment.join(', ').replaceAll('|', ' o ').replaceAll('_', ' ')) : 'peso corporal'}</p>
      <p class="small">Sugerido: <b>${ex.defaults.sets} × ${ex.defaults.reps} ${ex.kind === 'time' ? 's' : 'reps'}</b>, descanso ${ex.defaults.rest} s</p>
      <h3>Postura y ejecución</h3><ul>${ex.cues.map((c) => `<li>${esc(c)}</li>`).join('')}</ul>
      <h3>Respiración</h3><p>${esc(ex.breathing)}</p>
      <h3>Errores frecuentes</h3><ul>${ex.errors.map((c) => `<li>${esc(c)}</li>`).join('')}</ul>
    </div></div>`;
}
