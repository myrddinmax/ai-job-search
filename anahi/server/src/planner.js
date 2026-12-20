// Generador de rutinas basado en reglas, progresión de cargas y readiness.
// Misma lógica que android/.../domain/Planner.kt (versión offline).
import { EXERCISES, canDo } from './catalog.js';
import { GOALS } from './nutrition.js';

export const SCHEMES = {
  fuerza: { sets: 4, reps: 5, rest: 150 },
  hipertrofia: { sets: 3, reps: 10, rest: 90 },
  perder_grasa: { sets: 3, reps: 12, rest: 45 },
  recomposicion: { sets: 3, reps: 10, rest: 75 },
  mantenimiento: { sets: 3, reps: 12, rest: 60 },
};

const CONTRA = {
  rodilla: ['squat', 'squat_barbell', 'lunge', 'high_knees', 'jumping_jack'],
  hombro: ['overhead_press', 'bench_press', 'pull_up', 'triceps_overhead', 'push_up', 'chest_fly'],
  espalda: ['hinge', 'squat_barbell', 'kb_swing', 'crunch'],
  lumbar: ['hinge', 'squat_barbell', 'kb_swing', 'crunch'],
  muneca: ['push_up', 'mountain_climber'],
  muñeca: ['push_up', 'mountain_climber'],
};
export function blockedMotions(injuries = '') {
  const t = String(injuries).toLowerCase();
  const out = new Set();
  for (const [k, ms] of Object.entries(CONTRA)) if (t.includes(k)) ms.forEach((m) => out.add(m));
  return out;
}

const SLOTS = {
  full: ['piernas', 'espalda', 'pecho', 'gluteos', 'hombros', 'core', 'brazos', 'cardio'],
  upper: ['pecho', 'espalda', 'hombros', 'brazos', 'espalda', 'pecho', 'core', 'brazos'],
  lower: ['piernas', 'gluteos', 'piernas', 'gluteos', 'core', 'cardio', 'piernas', 'core'],
};

function splitFor(days) {
  if (days <= 3) return Array.from({ length: days }, (_, i) => ({ type: 'full', name: `Cuerpo completo ${'ABC'[i]}` }));
  const base = [{ type: 'upper', name: 'Tren superior A' }, { type: 'lower', name: 'Tren inferior A' }, { type: 'upper', name: 'Tren superior B' }, { type: 'lower', name: 'Tren inferior B' }];
  const extra = [{ type: 'full', name: 'Cuerpo completo' }, { type: 'full', name: 'Cuerpo completo + cardio' }, { type: 'full', name: 'Metabólico' }];
  return [...base, ...extra].slice(0, Math.min(days, 7));
}

/** Elige ejercicios para una sesión. variant rota la selección entre días. */
export function buildSession({ type = 'full', minutes = 45, equipment = [], goal = 'mantenimiento', level = 2, injuries = '', variant = 0, energy = 3, focus } = {}) {
  const scheme = { ...(SCHEMES[goal] ?? SCHEMES.mantenimiento) };
  const blocked = blockedMotions(injuries);
  const pool = EXERCISES.filter((e) => canDo(e, equipment) && e.level <= level + 1 && !blocked.has(e.motion));
  let slots = SLOTS[type] ?? SLOTS.full;
  if (focus && SLOTS[focus]) slots = SLOTS[focus];
  else if (focus) slots = [focus, focus, ...slots];
  // Ajuste por energía (readiness)
  if (energy <= 2) { scheme.sets = Math.max(2, scheme.sets - 1); scheme.rest += 15; }
  const perExercise = (scheme.sets * (scheme.reps * 4 + scheme.rest)) / 60 + 1; // min aprox.
  const count = Math.max(3, Math.min(8, Math.floor((minutes - 6) / perExercise)));
  const used = new Set();
  const picks = [];
  for (let i = 0; picks.length < count && i < slots.length * 2; i++) {
    const g = slots[i % slots.length];
    const cands = pool.filter((e) => e.group === g && !used.has(e.id) && !used.has('m:' + e.motion));
    if (!cands.length) continue;
    cands.sort((a, b) => Math.abs(a.level - level) - Math.abs(b.level - level));
    const e = cands[(variant + i) % Math.min(cands.length, 3)];
    used.add(e.id); used.add('m:' + e.motion);
    const timed = e.kind === 'time';
    picks.push({ exerciseId: e.id, name: e.name, sets: scheme.sets, reps: timed ? (goal === 'perder_grasa' ? 40 : 30) : scheme.reps, unit: timed ? 'segundos' : 'reps', rest: timed ? 30 : scheme.rest });
  }
  const est = Math.round(picks.reduce((s, p) => s + (p.sets * ((p.unit === 'reps' ? p.reps * 4 : p.reps) + p.rest)) / 60, 0) + 6);
  return { exercises: picks, estimatedMinutes: est, warmup: 'Calentamiento 5 min: movilidad articular + 2 series livianas del primer ejercicio.', cooldown: 'Vuelta a la calma: 3-5 min de estiramientos suaves.' };
}

export function generateRoutine(profile = {}, overrides = {}) {
  const days = Math.max(1, Math.min(7, Number(overrides.daysPerWeek ?? profile.daysPerWeek ?? 3)));
  const minutes = Number(overrides.minutes ?? profile.minutesPerSession ?? 45);
  const equipment = overrides.equipment ?? profile.equipment ?? [];
  const goal = overrides.goal ?? profile.goal ?? 'mantenimiento';
  const level = Number(profile.level ?? 2);
  const split = splitFor(days);
  return {
    name: `Plan ${days} días — ${(GOALS[goal]?.label ?? goal).toLowerCase()}`,
    source: 'reglas',
    goal,
    days: split.map((d, i) => ({ name: d.name, ...buildSession({ type: d.type, minutes, equipment, goal, level, injuries: profile.injuries, variant: i }) })),
    notes: profile.injuries ? `Se excluyeron ejercicios por: ${profile.injuries}. Consultá a un profesional de la salud ante dolor.` : '',
  };
}

/** Doble progresión. sets: [{reps, weightKg, done}] de la última sesión. */
export function suggestProgression(exercise, lastSets = [], targetReps = 10) {
  const done = lastSets.filter((s) => s.done !== false);
  if (!done.length) return { action: 'empezar', weightKg: null, reps: targetReps, reason: 'Sin historial: elegí un peso con el que llegues a las repeticiones con 2 de reserva.' };
  const w = Math.max(...done.map((s) => Number(s.weightKg) || 0));
  const allHit = done.length >= Math.min(lastSets.length, 2) && done.every((s) => Number(s.reps) >= targetReps);
  const misses = done.filter((s) => Number(s.reps) < targetReps - 2).length;
  const bodyweight = !w;
  const step = exercise?.equipment?.some((e) => e.includes('barra') && !e.includes('dominadas')) ? 2.5 : 1;
  if (bodyweight) return allHit ? { action: 'subir', weightKg: 0, reps: targetReps + 2, reason: 'Completaste todo: sumá 2 repeticiones o una variante más difícil.' } : { action: 'mantener', weightKg: 0, reps: targetReps, reason: 'Consolidá las repeticiones actuales.' };
  if (allHit) return { action: 'subir', weightKg: Math.round((w + step) * 2) / 2, reps: targetReps, reason: `Completaste todas las series: subí ${step} kg.` };
  if (misses >= 2) return { action: 'bajar', weightKg: Math.round(w * 0.95 * 2) / 2, reps: targetReps, reason: 'Quedaste lejos del objetivo en varias series: bajá ~5% y priorizá la técnica.' };
  return { action: 'mantener', weightKg: w, reps: targetReps, reason: 'Mantené el peso hasta completar todas las repeticiones.' };
}

/** Readiness 0-100 a partir de sueño, energía y ánimo. */
export function readiness({ sleepHours, sleepQuality, energy, mood } = {}) {
  let score = 70; const notes = [];
  if (sleepHours != null) { score += (Math.min(sleepHours, 9) - 7) * 8; if (sleepHours < 6) notes.push(`Dormiste ${sleepHours} h: menos de lo recomendado (7-9 h).`); }
  if (sleepQuality != null) score += (sleepQuality - 3) * 4;
  if (energy != null) { score += (energy - 3) * 8; if (energy <= 2) notes.push('Energía baja reportada.'); }
  if (mood != null) score += (mood - 3) * 3;
  score = Math.max(0, Math.min(100, Math.round(score)));
  const level = score >= 75 ? 'alta' : score >= 50 ? 'media' : 'baja';
  const recommendation = level === 'alta' ? 'Buen día para entrenar con intensidad normal o intentar progresar cargas.'
    : level === 'media' ? 'Entrená normal pero sin buscar récords; escuchá al cuerpo.'
    : 'Reducí el volumen ~30% (una serie menos por ejercicio), bajá la intensidad 10% o hacé movilidad y caminata. Si te sentís mal, descansá.';
  return { score, level, recommendation, notes, adjust: level === 'baja' ? { setsDelta: -1, intensityPct: -10 } : { setsDelta: 0, intensityPct: 0 } };
}
