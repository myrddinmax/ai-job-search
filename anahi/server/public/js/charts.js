// Gráficos SVG livianos: una serie por gráfico, un solo eje, línea de meta opcional,
// tooltip al pasar el mouse y vista de tabla accesible.
import { esc } from './ui.js';

const W = 640, H = 220, PAD = { l: 40, r: 14, t: 14, b: 28 };

function niceMax(v) {
  if (v <= 0) return 1;
  const p = 10 ** Math.floor(Math.log10(v));
  return Math.ceil(v / p / 2) * p * 2;
}

/** points: [{x: label, y: number|null}] ; kind: 'line' | 'bar' */
export function chart(el, { points, kind = 'bar', color = 'var(--primary)', target, targetLabel = 'Meta', unit = '', name = '', yMin }) {
  const vals = points.map((p) => p.y).filter((v) => v != null);
  if (!vals.length) { el.innerHTML = `<div class="empty small">Sin datos en este período.</div>`; return; }
  let min = yMin ?? (kind === 'bar' ? 0 : Math.floor(Math.min(...vals) - 1));
  let max = niceMax(Math.max(...vals, target ?? 0, min + 1));
  if (kind === 'line') max = Math.ceil(Math.max(...vals, target ?? -Infinity) + 1);
  const iw = W - PAD.l - PAD.r, ih = H - PAD.t - PAD.b;
  const n = points.length;
  const xAt = (i) => PAD.l + (kind === 'bar' ? (i + 0.5) * (iw / n) : n === 1 ? iw / 2 : (i * iw) / (n - 1));
  const yAt = (v) => PAD.t + ih - ((v - min) / (max - min)) * ih;
  const ticks = [0, 0.5, 1].map((f) => min + (max - min) * f);
  let marks = '';
  if (kind === 'bar') {
    const bw = Math.max(3, Math.min(26, iw / n - 4));
    points.forEach((p, i) => {
      if (p.y == null) return;
      const x = xAt(i) - bw / 2, y = yAt(p.y), h = Math.max(1, yAt(min) - y);
      const r = Math.min(4, bw / 2, h);
      marks += `<path d="M${x},${y + h}V${y + r}q0,-${r} ${r},-${r}h${bw - 2 * r}q${r},0 ${r},${r}V${y + h}Z" fill="${color}"/>`;
    });
  } else {
    const pts = points.map((p, i) => (p.y == null ? null : [xAt(i), yAt(p.y)])).filter(Boolean);
    marks += `<polyline points="${pts.map((p) => p.join(',')).join(' ')}" fill="none" stroke="${color}" stroke-width="2" stroke-linejoin="round" stroke-linecap="round"/>`;
    for (const [x, y] of pts) marks += `<circle cx="${x}" cy="${y}" r="4" fill="${color}" stroke="var(--surface)" stroke-width="2"/>`;
  }
  const step = Math.ceil(n / 8);
  const xl = points.map((p, i) => (i % step === 0 || (i === n - 1 && (n - 1) % step >= step / 2) ? `<text class="axis" x="${xAt(i)}" y="${H - 8}" text-anchor="middle">${esc(p.x)}</text>` : '')).join('');
  const tl = target != null ? `<line x1="${PAD.l}" x2="${W - PAD.r}" y1="${yAt(target)}" y2="${yAt(target)}" stroke="var(--muted)" stroke-dasharray="4 4" stroke-width="1.5"/><text class="axis tl" x="${W - PAD.r}" y="${yAt(target) - 5}" text-anchor="end">${esc(targetLabel)} ${Math.round(target)}${unit}</text>` : '';
  el.classList.add('chart');
  el.innerHTML = `<svg viewBox="0 0 ${W} ${H}" role="img" aria-label="${esc(name)}">
    <g class="grid">${ticks.map((t) => `<line x1="${PAD.l}" x2="${W - PAD.r}" y1="${yAt(t)}" y2="${yAt(t)}"/><text class="axis" x="${PAD.l - 6}" y="${yAt(t) + 4}" text-anchor="end">${Math.round(t)}</text>`).join('')}</g>
    ${marks}${tl}${xl}<rect class="hit" x="${PAD.l}" y="0" width="${iw}" height="${H}" fill="transparent"/>
    <line class="cross" y1="${PAD.t}" y2="${PAD.t + ih}" stroke="var(--muted)" stroke-width="1" opacity="0"/></svg>
    <div class="tip" role="presentation"></div>
    <details class="small" style="margin-top:6px"><summary class="muted">Ver tabla</summary><table class="t"><thead><tr><th>Fecha</th><th class="n">${esc(name)}</th></tr></thead><tbody>${points.filter((p) => p.y != null).map((p) => `<tr><td>${esc(p.full || p.x)}</td><td class="n">${p.y}${unit}</td></tr>`).join('')}</tbody></table></details>`;
  const svg = el.querySelector('svg'), tip = el.querySelector('.tip'), cross = el.querySelector('.cross');
  const move = (ev) => {
    const b = svg.getBoundingClientRect();
    const sx = ((ev.clientX - b.left) / b.width) * W;
    let best = 0, bd = Infinity;
    points.forEach((p, i) => { const d = Math.abs(xAt(i) - sx); if (p.y != null && d < bd) { bd = d; best = i; } });
    const p = points[best];
    cross.setAttribute('x1', xAt(best)); cross.setAttribute('x2', xAt(best)); cross.setAttribute('opacity', kind === 'line' ? 0.6 : 0);
    tip.textContent = `${p.full || p.x}: ${p.y}${unit}`;
    tip.style.left = (xAt(best) / W) * b.width + 'px';
    tip.style.top = (yAt(p.y) / H) * b.height + 'px';
    tip.style.opacity = 1;
  };
  svg.addEventListener('pointermove', move);
  svg.addEventListener('pointerleave', () => { tip.style.opacity = 0; cross.setAttribute('opacity', 0); });
}
