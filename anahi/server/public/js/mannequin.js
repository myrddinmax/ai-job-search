// Anahí — maniquí 3D procedural (cinemática directa + proyección en perspectiva).
// Sin dependencias: funciona en navegador y en Node. La versión Android (Kotlin)
// replica exactamente estas fórmulas (ver android/.../anim/Mannequin.kt).

export const RIG = {
  hipW: 0.095, thigh: 0.44, shin: 0.43, foot: 0.15, torso: 0.5, shoulderW: 0.19,
  upper: 0.29, fore: 0.26, hand: 0.08, neck: 0.06, headR: 0.11,
};

const DEF = {
  trunk: 0, pitch: 0, rootZ: 0,
  thigh: [0, 4], shin: [0, 4], foot: [90, 0], arm: [6, 90], fore: [8, 40],
};
const SEGS = ['thigh', 'shin', 'foot', 'arm', 'fore'];
const rad = (d) => (d * Math.PI) / 180;

/** Dirección unitaria desde [elevación, azimut]; side = +1 izquierda, -1 derecha. */
export function dir([e, az], side) {
  const se = Math.sin(rad(e));
  return [side * se * Math.sin(rad(az)), -Math.cos(rad(e)), se * Math.cos(rad(az))];
}
const add = (a, b, k = 1) => [a[0] + b[0] * k, a[1] + b[1] * k, a[2] + b[2] * k];

function seg(pose, name, sideKey) {
  return pose[name + sideKey] ?? pose[name] ?? DEF[name];
}
/** Acepta [elev, azimut] o un vector unitario [x, y, z]. */
function segDir(pose, name, sideKey, side) {
  const v = seg(pose, name, sideKey);
  return v.length === 3 ? v : dir(v, side);
}

/** Cinemática directa: devuelve un mapa de puntos 3D en coordenadas de mundo. */
export function computePoints(pose, ground = 'feet') {
  const tr = rad(pose.trunk ?? 0);
  const t = [0, Math.cos(tr), Math.sin(tr)];
  const P = { pelvis: [0, 0, 0] };
  P.neck = add(P.pelvis, t, RIG.torso);
  P.head = add(P.neck, t, RIG.neck + RIG.headR);
  for (const [k, s] of [['L', 1], ['R', -1]]) {
    P['shoulder' + k] = add(add(P.neck, [s * RIG.shoulderW, 0, 0]), t, -0.04);
    P['hip' + k] = [s * RIG.hipW, 0, 0];
    P['knee' + k] = add(P['hip' + k], segDir(pose, 'thigh', k, s), RIG.thigh);
    P['ankle' + k] = add(P['knee' + k], segDir(pose, 'shin', k, s), RIG.shin);
    const fd = segDir(pose, 'foot', k, s);
    P['toe' + k] = add(P['ankle' + k], fd, RIG.foot);
    P['heel' + k] = add(P['ankle' + k], fd, -0.05);
    P['elbow' + k] = add(P['shoulder' + k], segDir(pose, 'arm', k, s), RIG.upper);
    const ad = segDir(pose, 'fore', k, s);
    P['wrist' + k] = add(P['elbow' + k], ad, RIG.fore);
    P['hand' + k] = add(P['wrist' + k], ad, RIG.hand);
  }
  // Rotación global (pitch alrededor de X).
  const p = rad(pose.pitch ?? 0);
  const c = Math.cos(p), sn = Math.sin(p);
  for (const k of Object.keys(P)) {
    const [x, y, z] = P[k];
    P[k] = [x, y * c - z * sn, y * sn + z * c];
  }
  // Apoyo en el piso.
  let dy = 0;
  if (typeof ground === 'number') dy = ground - P.pelvis[1];
  else if (ground && typeof ground === 'object' && 'hands' in ground) dy = ground.hands - (P.handL[1] + P.handR[1]) / 2;
  else {
    const keys = ground === 'lowest' ? Object.keys(P) : ['toeL', 'toeR', 'heelL', 'heelR'];
    let min = Infinity;
    for (const k of keys) {
      const r = k === 'head' ? RIG.headR : 0.03;
      min = Math.min(min, P[k][1] - r);
    }
    dy = -min;
  }
  const dz = pose.rootZ ?? 0;
  for (const k of Object.keys(P)) P[k] = [P[k][0], P[k][1] + dy, P[k][2] + dz];
  return P;
}

const ease = (u) => 0.5 - 0.5 * Math.cos(Math.PI * u);

/** Interpola el movimiento en la fase [0,1). Los segmentos se interpolan como
 * vectores de dirección (no como ángulos) para evitar giros por el costado. */
export function samplePose(motion, phase) {
  const fr = motion.frames;
  phase = ((phase % 1) + 1) % 1;
  let i = fr.length - 1;
  for (let j = 0; j < fr.length; j++) if (fr[j].t <= phase) i = j;
  const a = fr[i], b = fr[(i + 1) % fr.length];
  const tb = i + 1 < fr.length ? b.t : 1;
  const u = ease((phase - a.t) / Math.max(1e-6, tb - a.t));
  const pose = {};
  for (const k of ['trunk', 'pitch', 'rootZ']) {
    const va = a[k] ?? DEF[k], vb = b[k] ?? DEF[k];
    pose[k] = va + (vb - va) * u;
  }
  for (const s of SEGS) for (const [side, sg] of [['L', 1], ['R', -1]]) {
    const da = dir(seg(a, s, side), sg), db = dir(seg(b, s, side), sg);
    let v = [0, 1, 2].map((n) => da[n] + (db[n] - da[n]) * u);
    const len = Math.hypot(...v);
    if (len < 0.25) {
      const ea = seg(a, s, side), eb = seg(b, s, side);
      v = dir([ea[0] + (eb[0] - ea[0]) * u, ea[1] + (eb[1] - ea[1]) * u], sg);
    } else v = v.map((x) => x / len);
    pose[s + side] = v;
  }
  return { pose, frame: a, index: i };
}

export function motionPoints(motion, phase) {
  const { pose, frame, index } = samplePose(motion, phase);
  return { points: computePoints(pose, motion.ground ?? 'feet'), frame, index };
}

// ------------------------------------------------------------------ Render
export const THEMES = {
  light: { bg: '#FBF7F2', floor: '#E9DFD3', grid: '#E2D6C8', near: '#C7826F', far: '#9F6A5D', torso: '#B9766A', head: '#D99A85', prop: '#4C5A52', plate: '#2F3A34', bench: '#B9A58F', shadow: 'rgba(80,60,50,0.18)' },
  dark: { bg: '#1B1E1C', floor: '#262B28', grid: '#303733', near: '#E3A48F', far: '#B47F6E', torso: '#C98D7B', head: '#EBB4A0', prop: '#C9D3CD', plate: '#8FA096', bench: '#5B5248', shadow: 'rgba(0,0,0,0.35)' },
};

export function makeCamera(yawDeg = 30, elevDeg = 12, dist = 4.2, target = [0, 0.85, 0]) {
  return { yaw: rad(yawDeg), elev: rad(elevDeg), dist, target };
}

function project(p, cam, w, h) {
  let x = p[0] - cam.target[0], y = p[1] - cam.target[1], z = p[2] - cam.target[2];
  const cy = Math.cos(cam.yaw), sy = Math.sin(cam.yaw);
  [x, z] = [x * cy + z * sy, -x * sy + z * cy];
  const ce = Math.cos(cam.elev), se = Math.sin(cam.elev);
  [y, z] = [y * ce - z * se, y * se + z * ce];
  const depth = cam.dist - z;
  const f = Math.min(w, h) * 1.25;
  const s = f / depth;
  return { x: w / 2 + x * s, y: h * 0.55 - y * s, s, depth };
}

/** Dibuja el maniquí en un contexto 2D de canvas. */
export function draw(ctx, w, h, P, cam, { theme = THEMES.light, props = [] } = {}) {
  ctx.fillStyle = theme.bg;
  ctx.fillRect(0, 0, w, h);
  const pr = (p) => project(p, cam, w, h);
  // Piso: anillos concéntricos
  ctx.lineWidth = 1;
  for (const r of [0.6, 1.0, 1.4]) {
    ctx.beginPath();
    for (let a = 0; a <= 64; a++) {
      const q = pr([Math.cos((a / 64) * 2 * Math.PI) * r, 0, Math.sin((a / 64) * 2 * Math.PI) * r]);
      a ? ctx.lineTo(q.x, q.y) : ctx.moveTo(q.x, q.y);
    }
    ctx.strokeStyle = theme.grid;
    ctx.stroke();
  }
  // Sombra
  const sh = pr([P.pelvis[0], 0, P.pelvis[2]]);
  ctx.fillStyle = theme.shadow;
  ctx.beginPath();
  ctx.ellipse(sh.x, sh.y, 0.42 * sh.s, 0.12 * sh.s, 0, 0, Math.PI * 2);
  ctx.fill();

  const items = [];
  const limb = (a, b, width, color) => {
    const A = pr(P[a]), B = pr(P[b]);
    items.push({ depth: (A.depth + B.depth) / 2, fn: () => {
      ctx.strokeStyle = color; ctx.lineCap = 'round';
      ctx.lineWidth = width * (A.s + B.s) / 2;
      ctx.beginPath(); ctx.moveTo(A.x, A.y); ctx.lineTo(B.x, B.y); ctx.stroke();
    } });
  };
  const box3 = (min, max, color) => {
    const c = [[min[0], min[1], min[2]], [max[0], min[1], min[2]], [max[0], max[1], min[2]], [min[0], max[1], min[2]],
      [min[0], min[1], max[2]], [max[0], min[1], max[2]], [max[0], max[1], max[2]], [min[0], max[1], max[2]]].map(pr);
    const faces = [[3, 2, 6, 7], [0, 1, 2, 3], [4, 5, 6, 7], [0, 3, 7, 4], [1, 2, 6, 5]];
    for (const f of faces) {
      const d = f.reduce((s, i) => s + c[i].depth, 0) / 4;
      items.push({ depth: d + 0.3, fn: () => {
        ctx.fillStyle = color; ctx.strokeStyle = 'rgba(0,0,0,0.12)'; ctx.lineWidth = 1;
        ctx.beginPath(); f.forEach((i, n) => (n ? ctx.lineTo(c[i].x, c[i].y) : ctx.moveTo(c[i].x, c[i].y)));
        ctx.closePath(); ctx.fill(); ctx.stroke();
      } });
    }
  };
  const sideColor = (k) => {
    // El lado más cercano a la cámara se dibuja con el color "near".
    const dl = pr(P.shoulderL).depth, dr = pr(P.shoulderR).depth;
    const nearL = dl < dr;
    return (k === 'L') === nearL ? theme.near : theme.far;
  };
  for (const k of ['L', 'R']) {
    const col = sideColor(k);
    limb('hip' + k, 'knee' + k, 0.12, col);
    limb('knee' + k, 'ankle' + k, 0.095, col);
    limb('heel' + k, 'toe' + k, 0.06, col);
    limb('shoulder' + k, 'elbow' + k, 0.085, col);
    limb('elbow' + k, 'wrist' + k, 0.07, col);
    limb('wrist' + k, 'hand' + k, 0.06, col);
  }
  // Torso: polígono cadera-hombros
  const T = ['hipL', 'hipR', 'shoulderR', 'shoulderL'].map((k) => pr(P[k]));
  items.push({ depth: T.reduce((s, q) => s + q.depth, 0) / 4, fn: () => {
    ctx.fillStyle = theme.torso; ctx.strokeStyle = theme.torso; ctx.lineJoin = 'round';
    ctx.lineWidth = 0.12 * T[0].s;
    ctx.beginPath(); T.forEach((q, n) => (n ? ctx.lineTo(q.x, q.y) : ctx.moveTo(q.x, q.y)));
    ctx.closePath(); ctx.fill(); ctx.stroke();
  } });
  limb('pelvis', 'neck', 0.02, theme.torso);
  const H = pr(P.head), N = pr(P.neck);
  items.push({ depth: N.depth, fn: () => {
    ctx.strokeStyle = theme.torso; ctx.lineWidth = 0.07 * N.s; ctx.lineCap = 'round';
    ctx.beginPath(); ctx.moveTo(N.x, N.y); ctx.lineTo(H.x, H.y); ctx.stroke();
  } });
  items.push({ depth: H.depth - 0.05, fn: () => {
    ctx.fillStyle = theme.head; ctx.beginPath(); ctx.arc(H.x, H.y, RIG.headR * H.s, 0, Math.PI * 2); ctx.fill();
  } });

  // Accesorios
  const mid = (a, b) => [(a[0] + b[0]) / 2, (a[1] + b[1]) / 2, (a[2] + b[2]) / 2];
  const bar = (a, b, wdt, color) => {
    const A = pr(a), B = pr(b);
    items.push({ depth: Math.min(A.depth, B.depth) - 0.01, fn: () => {
      ctx.strokeStyle = color; ctx.lineCap = 'round'; ctx.lineWidth = Math.max(2, wdt * (A.s + B.s) / 2);
      ctx.beginPath(); ctx.moveTo(A.x, A.y); ctx.lineTo(B.x, B.y); ctx.stroke();
    } });
  };
  const disc = (p, r, color, dOff = -0.02) => {
    const Q = pr(p);
    items.push({ depth: Q.depth + dOff, fn: () => { ctx.fillStyle = color; ctx.beginPath(); ctx.arc(Q.x, Q.y, r * Q.s, 0, Math.PI * 2); ctx.fill(); } });
  };
  for (const prop of props) {
    if (prop === 'mancuernas' || prop === 'dumbbells') {
      for (const k of ['L', 'R']) {
        const h = P['hand' + k];
        const a = add(h, [-0.1, 0, 0]), b = add(h, [0.1, 0, 0]);
        bar(a, b, 0.025, theme.prop); disc(a, 0.055, theme.plate, -0.03); disc(b, 0.055, theme.plate, -0.03);
      }
    } else if (prop === 'barra' || prop === 'barbell') {
      const m = mid(P.handL, P.handR);
      const a = add(m, [-0.85, 0, 0]), b = add(m, [0.85, 0, 0]);
      bar(a, b, 0.028, theme.prop);
      for (const e of [a, b]) disc(e, 0.15, theme.plate, -0.05);
    } else if (prop === 'kettlebell') {
      const m = add(mid(P.handL, P.handR), [0, -0.1, 0]);
      disc(m, 0.1, theme.plate, -0.04);
    } else if (prop === 'goblet') {
      const m = add(mid(P.handL, P.handR), [0, 0.02, 0.02]);
      disc(m, 0.08, theme.plate, -0.06);
    } else if (prop === 'banco' || prop === 'bench') {
      box3([-0.18, 0, -0.75], [0.18, 0.42, 0.35], theme.bench);
    } else if (prop === 'barra_dominadas' || prop === 'pullup_bar') {
      const y = (P.handL[1] + P.handR[1]) / 2 + 0.02, z = (P.handL[2] + P.handR[2]) / 2;
      bar([-0.7, y, z], [0.7, y, z], 0.03, theme.prop);
      bar([-0.7, 0, z], [-0.7, y, z], 0.03, theme.prop);
      bar([0.7, 0, z], [0.7, y, z], 0.03, theme.prop);
    } else if (prop === 'banda' || prop === 'band') {
      const a = P.handL, b = P.handR, fl = [(a[0] + b[0]) / 2, 0.02, (a[2] + b[2]) / 2 + 0.05];
      bar(a, fl, 0.012, '#7FA88E'); bar(b, fl, 0.012, '#7FA88E');
    } else if (prop === 'colchoneta' || prop === 'mat') {
      const c = [[-0.4, 0.005, -1.1], [0.4, 0.005, -1.1], [0.4, 0.005, 1.1], [-0.4, 0.005, 1.1]].map(pr);
      items.push({ depth: 99, fn: () => { ctx.fillStyle = '#A9C2B0'; ctx.globalAlpha = 0.55; ctx.beginPath(); c.forEach((q, n) => (n ? ctx.lineTo(q.x, q.y) : ctx.moveTo(q.x, q.y))); ctx.closePath(); ctx.fill(); ctx.globalAlpha = 1; } });
    }
  }
  items.sort((a, b) => b.depth - a.depth);
  for (const it of items) it.fn();
}

/** Centro y distancia sugeridos para encuadrar un movimiento completo. */
export function frameMotion(motion) {
  let min = [Infinity, Infinity, Infinity], max = [-Infinity, -Infinity, -Infinity];
  for (let i = 0; i < 12; i++) {
    const { points } = motionPoints(motion, i / 12);
    for (const p of Object.values(points)) for (let a = 0; a < 3; a++) { min[a] = Math.min(min[a], p[a]); max[a] = Math.max(max[a], p[a]); }
  }
  const target = [(min[0] + max[0]) / 2, (min[1] + max[1]) / 2, (min[2] + max[2]) / 2];
  const size = Math.max(max[1] - min[1], max[2] - min[2], max[0] - min[0]);
  return { target, dist: Math.max(2.6, size * 2.2) };
}
