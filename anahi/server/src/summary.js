// Resúmenes diarios y reportes de progreso calculados a partir de los registros.
import * as store from './store.js';
import { computeTargets, bmi } from './nutrition.js';
import { readiness } from './planner.js';
import { config } from './config.js';

export function today(tz = config.defaultTimezone, d = new Date()) {
  return new Intl.DateTimeFormat('en-CA', { timeZone: tz, year: 'numeric', month: '2-digit', day: '2-digit' }).format(d);
}
export function nowTime(tz = config.defaultTimezone, d = new Date()) {
  return new Intl.DateTimeFormat('es-PY', { timeZone: tz, hour: '2-digit', minute: '2-digit', hour12: false }).format(d);
}
export function addDays(date, n) {
  const d = new Date(date + 'T12:00:00Z');
  d.setUTCDate(d.getUTCDate() + n);
  return d.toISOString().slice(0, 10);
}

export function getProfile(db, userId) {
  return store.get(db, userId, 'profile', 'me') || {};
}
export function tzOf(profile) { return profile.timezone || config.defaultTimezone; }

export function latestWeight(db, userId, upTo) {
  const rows = store.list(db, userId, 'body', { to: upTo }).filter((r) => r.weightKg);
  return rows.length ? rows[rows.length - 1] : null;
}

const sum = (arr, k) => Math.round(arr.reduce((s, x) => s + (Number(x[k]) || 0), 0) * 10) / 10;

export function dailySummary(db, userId, date) {
  const profile = getProfile(db, userId);
  date ||= today(tzOf(profile));
  const lw = latestWeight(db, userId, date);
  const targets = computeTargets(profile, lw?.weightKg);
  const foods = store.list(db, userId, 'food', { from: date, to: date });
  const water = store.list(db, userId, 'water', { from: date, to: date });
  const workouts = store.list(db, userId, 'workout', { from: date, to: date });
  const sleep = store.list(db, userId, 'sleep', { from: date, to: date }).pop();
  const mood = store.list(db, userId, 'mood', { from: date, to: date }).pop();
  const plans = store.list(db, userId, 'plan', { from: date, to: date });
  const consumed = { kcal: Math.round(sum(foods, 'kcal')), protein: sum(foods, 'protein'), carbs: sum(foods, 'carbs'), fat: sum(foods, 'fat'), fiber: sum(foods, 'fiber'), waterMl: sum(water, 'ml') };
  const remaining = {};
  for (const k of ['kcal', 'protein', 'carbs', 'fat', 'fiber', 'waterMl']) remaining[k] = Math.round((targets[k] - consumed[k]) * 10) / 10;
  const meals = {};
  for (const f of foods) (meals[f.meal || 'otros'] ||= []).push({ id: f.id, name: f.name, grams: f.grams, kcal: f.kcal, protein: f.protein, estimated: !!f.estimated, source: f.source });
  return {
    date, targets, consumed, remaining,
    estimatedShare: foods.length ? Math.round((foods.filter((f) => f.estimated).length / foods.length) * 100) : 0,
    meals,
    workouts: workouts.map((w) => ({ id: w.id, name: w.name, status: w.status, durationMin: Math.round((w.durationSec || 0) / 60), exercises: (w.exercises || []).length })),
    planned: plans.map((p) => ({ id: p.id, routineId: p.routineId, dayIndex: p.dayIndex, name: p.name, done: !!p.done })),
    sleep: sleep ? { hours: sleep.hours, quality: sleep.quality } : null,
    mood: mood ? { mood: mood.mood, energy: mood.energy } : null,
    readiness: readiness({ sleepHours: sleep?.hours, sleepQuality: sleep?.quality, energy: mood?.energy, mood: mood?.mood }),
    weightKg: lw?.weightKg ?? profile.weightKg ?? null,
    bmi: bmi(lw?.weightKg ?? profile.weightKg, profile.heightCm),
  };
}

function volume(w) {
  let v = 0, sets = 0;
  for (const e of w.exercises || []) for (const s of e.sets || []) if (s.done !== false) { sets++; v += (Number(s.reps) || 0) * (Number(s.weightKg) || 0); }
  return { v, sets };
}

/** Reporte semanal de las últimas N semanas (para comparar evolución). */
export function progressReport(db, userId, weeks = 4, endDate) {
  const profile = getProfile(db, userId);
  endDate ||= today(tzOf(profile));
  const startDate = addDays(endDate, -7 * weeks + 1);
  const all = {};
  for (const c of ['food', 'water', 'workout', 'body', 'sleep', 'mood']) all[c] = store.list(db, userId, c, { from: startDate, to: endDate });
  const targets = computeTargets(profile, latestWeight(db, userId, endDate)?.weightKg);
  const out = [];
  for (let i = 0; i < weeks; i++) {
    const from = addDays(startDate, i * 7), to = addDays(from, 6);
    const inW = (r) => r.date >= from && r.date <= to;
    const f = all.food.filter(inW), days = new Set(f.map((x) => x.date)).size || 1;
    const ws = all.workout.filter(inW).filter((w) => w.status !== 'en_curso');
    const vol = ws.map(volume);
    const weights = all.body.filter(inW).filter((b) => b.weightKg).map((b) => Number(b.weightKg));
    const sl = all.sleep.filter(inW);
    const md = all.mood.filter(inW);
    const proteinDays = Object.values(f.reduce((m, x) => ((m[x.date] = (m[x.date] || 0) + (Number(x.protein) || 0)), m), {}));
    out.push({
      week: `${from} → ${to}`,
      daysLoggedFood: new Set(f.map((x) => x.date)).size,
      avgKcal: Math.round(sum(f, 'kcal') / days),
      avgProtein: Math.round(sum(f, 'protein') / days),
      proteinTargetHitDays: proteinDays.filter((p) => p >= targets.protein * 0.9).length,
      avgWaterMl: Math.round(sum(all.water.filter(inW), 'ml') / 7),
      workouts: ws.length,
      totalSets: vol.reduce((s, x) => s + x.sets, 0),
      volumeKg: Math.round(vol.reduce((s, x) => s + x.v, 0)),
      weightAvgKg: weights.length ? Math.round((weights.reduce((a, b) => a + b, 0) / weights.length) * 10) / 10 : null,
      avgSleepH: sl.length ? Math.round((sum(sl, 'hours') / sl.length) * 10) / 10 : null,
      avgEnergy: md.length ? Math.round((sum(md, 'energy') / md.length) * 10) / 10 : null,
    });
  }
  const wts = out.map((w) => w.weightAvgKg).filter((x) => x != null);
  return {
    from: startDate, to: endDate, targets: { kcal: targets.kcal, protein: targets.protein, waterMl: targets.waterMl, workoutsPerWeek: profile.daysPerWeek ?? null },
    weeks: out,
    weightChangeKg: wts.length >= 2 ? Math.round((wts[wts.length - 1] - wts[0]) * 10) / 10 : null,
    goal: profile.goal ?? null,
    note: 'Los valores de alimentos estimados por IA o tablas son aproximados.',
  };
}
