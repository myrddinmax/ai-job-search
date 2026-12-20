// Metas nutricionales. Misma fórmula que android/.../domain/Targets.kt
export const ACTIVITY = { sedentario: 1.2, ligero: 1.375, moderado: 1.55, activo: 1.725, muy_activo: 1.9 };
export const GOALS = {
  perder_grasa: { kcal: -0.2, proteinPerKg: 2.0, label: 'Pérdida de grasa' },
  hipertrofia: { kcal: 0.1, proteinPerKg: 1.8, label: 'Hipertrofia' },
  fuerza: { kcal: 0.05, proteinPerKg: 1.8, label: 'Fuerza' },
  recomposicion: { kcal: -0.1, proteinPerKg: 2.0, label: 'Recomposición corporal' },
  mantenimiento: { kcal: 0, proteinPerKg: 1.6, label: 'Mantenimiento' },
};

export function ageFrom(profile, now = new Date()) {
  if (profile.age) return Number(profile.age);
  if (profile.birthYear) return now.getFullYear() - Number(profile.birthYear);
  return 30;
}

/** Calcula metas diarias (Mifflin-St Jeor). Las metas manuales del perfil tienen prioridad. */
export function computeTargets(profile = {}, latestWeightKg) {
  const w = Number(latestWeightKg || profile.weightKg || 65);
  const h = Number(profile.heightCm || 165);
  const a = ageFrom(profile);
  const sexAdj = profile.sex === 'm' ? 5 : -161;
  const bmr = 10 * w + 6.25 * h - 5 * a + sexAdj;
  const tdee = bmr * (ACTIVITY[profile.activity] ?? 1.375);
  const goal = GOALS[profile.goal] ?? GOALS.mantenimiento;
  let kcal = Math.round((tdee * (1 + goal.kcal)) / 10) * 10;
  kcal = Math.max(kcal, Math.round(bmr / 10) * 10); // nunca por debajo del metabolismo basal
  const protein = Math.round(w * goal.proteinPerKg);
  const fat = Math.round((kcal * 0.27) / 9);
  const carbs = Math.max(0, Math.round((kcal - protein * 4 - fat * 9) / 4));
  const fiber = Math.round((kcal / 1000) * 14);
  const waterMl = Math.round((w * 35) / 50) * 50;
  const computed = { kcal, protein, carbs, fat, fiber, waterMl, bmr: Math.round(bmr), tdee: Math.round(tdee) };
  const manual = profile.targets || {};
  const out = { ...computed };
  for (const k of ['kcal', 'protein', 'carbs', 'fat', 'fiber', 'waterMl']) if (manual[k]) out[k] = Number(manual[k]);
  out.manual = Object.keys(manual).filter((k) => manual[k]);
  return out;
}

export function bmi(weightKg, heightCm) {
  if (!weightKg || !heightCm) return null;
  const v = weightKg / (heightCm / 100) ** 2;
  const cat = v < 18.5 ? 'bajo peso' : v < 25 ? 'rango saludable' : v < 30 ? 'sobrepeso' : 'obesidad';
  return { value: Math.round(v * 10) / 10, category: cat, note: 'El IMC es una referencia poblacional; no distingue masa muscular de grasa.' };
}
