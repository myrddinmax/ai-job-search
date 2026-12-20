// Catálogos compartidos (ejercicios, alimentos, movimientos) desde ../shared.
import fs from 'node:fs';
import path from 'node:path';
import { SHARED_DIR } from './config.js';

const load = (f) => JSON.parse(fs.readFileSync(path.join(SHARED_DIR, f), 'utf8'));
export const EXERCISES = load('exercises.json').exercises;
export const FOODS = load('foods.json').foods;
export const MOTIONS = load('motions.json').motions;
export const EXERCISE_BY_ID = Object.fromEntries(EXERCISES.map((e) => [e.id, e]));

export const norm = (s) => String(s || '').normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase().trim();

export const EQUIPMENT = {
  mancuernas: 'Mancuernas', barra: 'Barra olímpica', kettlebell: 'Kettlebell', banco: 'Banco',
  banda: 'Banda elástica', barra_dominadas: 'Barra de dominadas', maquina: 'Máquinas de gimnasio', polea: 'Polea',
};
export const GYM_EQUIPMENT = Object.keys(EQUIPMENT);

/** ¿El equipamiento disponible permite el ejercicio? */
export function canDo(ex, equipment = []) {
  const have = new Set(equipment);
  return ex.equipment.every((req) => req.split('|').some((r) => have.has(r)));
}

export function searchExercises({ query, group, muscle, equipment, custom = [] } = {}) {
  const q = norm(query), m = norm(muscle);
  return [...EXERCISES, ...custom].filter((e) =>
    (!group || e.group === group) &&
    (!m || e.muscles.some((x) => norm(x).includes(m)) || norm(e.group).includes(m)) &&
    (!q || norm(e.name).includes(q) || e.muscles.some((x) => norm(x).includes(q))) &&
    (!equipment || canDo(e, equipment)));
}

/** Búsqueda difusa de alimentos por tokens. */
export function searchFoods(query, limit = 10) {
  const toks = norm(query).split(/[^a-z0-9ñ]+/).filter((t) => t.length > 1);
  if (!toks.length) return [];
  const scored = FOODS.map((f) => {
    const n = norm(f.name);
    let s = 0;
    for (const t of toks) {
      const stem = t.length > 4 ? t.replace(/(es|s)$/, '') : t;
      if (new RegExp(`\\b${stem}`).test(n)) s += 2; else if (n.includes(stem)) s += 1;
    }
    if (n.startsWith(toks[0])) s += 1;
    return { f, s: s / (1 + n.split(' ').length * 0.08) };
  }).filter((x) => x.s > 0);
  scored.sort((a, b) => b.s - a.s);
  return scored.slice(0, limit).map((x) => x.f);
}

export function scaleFood(food, grams) {
  const k = grams / 100;
  const r = (v) => Math.round(v * k * 10) / 10;
  return { name: food.name, grams, kcal: Math.round(food.per100.kcal * k), protein: r(food.per100.protein), carbs: r(food.per100.carbs), fat: r(food.per100.fat), fiber: r(food.per100.fiber), foodId: food.id };
}

const NUM = { un: 1, una: 1, uno: 1, medio: 0.5, media: 0.5, dos: 2, tres: 3, cuatro: 4, cinco: 5, seis: 6, siete: 7, ocho: 8, nueve: 9, diez: 10 };

/** Interpreta texto libre ("2 huevos y una banana, 150 g de arroz") sin IA, usando la base local. */
export function parseFoodText(text) {
  const parts = String(text).split(/,|;|\s+y\s+|\s+con\s+|\s+más\s+|\n/i).map((s) => s.trim()).filter(Boolean);
  const items = [], unknown = [];
  for (const p of parts) {
    let qty = 1, grams = null;
    const g = p.match(/(\d+(?:[.,]\d+)?)\s*(g|gr|gramos|ml|cc)\b/i);
    if (g) grams = parseFloat(g[1].replace(',', '.'));
    else {
      const n = p.match(/^(\d+(?:[.,]\d+)?)/);
      if (n) qty = parseFloat(n[1].replace(',', '.'));
      else { const w = norm(p).split(' ')[0]; if (NUM[w]) qty = NUM[w]; }
    }
    const clean = p.replace(/\d+(?:[.,]\d+)?\s*(g|gr|gramos|ml|cc)?\b/gi, '').replace(/\b(de|del|la|el|los|las|un|una|uno|medio|media|porcion|porción|plato|vaso|taza)\b/gi, ' ');
    const [food] = searchFoods(clean, 1);
    if (!food) { unknown.push(p); continue; }
    const grams2 = grams ?? Math.round(food.portion.grams * qty);
    items.push({ ...scaleFood(food, grams2), estimated: true });
  }
  return { items, unknown };
}
