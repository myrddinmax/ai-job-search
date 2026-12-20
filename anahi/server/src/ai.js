// Cliente para cualquier API compatible con OpenAI Chat Completions
// (OpenAI, Ollama, LM Studio, OpenRouter, Groq, Together...).
import { config, aiEnabled } from './config.js';

export class AiUnavailable extends Error {
  constructor(msg = 'IA no configurada: definí AI_API_KEY (o AI_BASE_URL hacia un modelo local).') { super(msg); this.status = 503; }
}

export async function chat({ messages, tools, model = config.ai.model, json = false, temperature = 0.4 }) {
  if (!aiEnabled()) throw new AiUnavailable();
  const body = { model, messages, temperature };
  if (tools?.length) { body.tools = tools; body.tool_choice = 'auto'; }
  if (json) body.response_format = { type: 'json_object' };
  const r = await fetch(`${config.ai.baseUrl}/chat/completions`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', ...(config.ai.apiKey ? { Authorization: `Bearer ${config.ai.apiKey}` } : {}) },
    body: JSON.stringify(body),
    signal: AbortSignal.timeout(config.ai.timeoutMs),
  });
  if (!r.ok) {
    const t = await r.text().catch(() => '');
    throw Object.assign(new Error(`Error del proveedor de IA (${r.status}): ${t.slice(0, 300)}`), { status: 502 });
  }
  const j = await r.json();
  return { message: j.choices?.[0]?.message ?? { role: 'assistant', content: '' }, usage: j.usage };
}

const FOOD_JSON_SPEC = `Respondé SOLO con JSON: {"items":[{"name":string,"grams":number,"kcal":number,"protein":number,"carbs":number,"fat":number,"fiber":number,"confidence":"alta"|"media"|"baja"}],"notes":string}. Gramos = porción estimada consumida; nutrientes para esa porción (no por 100 g). Usá nombres en español latinoamericano. Si es un plato típico paraguayo, nombralo como tal (chipa, sopa paraguaya, mandioca, etc.).`;

export async function analyzeFoodPhoto(imageDataUrl, hint = '') {
  const { message } = await chat({
    model: config.ai.visionModel, json: true, temperature: 0.2,
    messages: [
      { role: 'system', content: 'Sos una nutricionista que estima porciones y nutrientes a partir de fotos. Sé conservadora y explicitá la incertidumbre. ' + FOOD_JSON_SPEC },
      { role: 'user', content: [{ type: 'text', text: 'Identificá los alimentos de la foto y estimá porciones y nutrientes.' + (hint ? ` Contexto: ${hint}` : '') }, { type: 'image_url', image_url: { url: imageDataUrl } }] },
    ],
  });
  return parseFoodJson(message.content);
}

export async function analyzeFoodText(text) {
  const { message } = await chat({
    json: true, temperature: 0.2,
    messages: [
      { role: 'system', content: 'Convertís descripciones de comidas en alimentos con porciones y nutrientes estimados. ' + FOOD_JSON_SPEC },
      { role: 'user', content: text },
    ],
  });
  return parseFoodJson(message.content);
}

function parseFoodJson(content) {
  let j;
  try { j = JSON.parse(String(content).replace(/^```(json)?|```$/g, '').trim()); } catch { throw Object.assign(new Error('La IA no devolvió JSON válido'), { status: 502 }); }
  const num = (v) => Math.max(0, Math.round((Number(v) || 0) * 10) / 10);
  return {
    items: (j.items || []).map((i) => ({ name: String(i.name || 'Alimento'), grams: num(i.grams), kcal: Math.round(num(i.kcal)), protein: num(i.protein), carbs: num(i.carbs), fat: num(i.fat), fiber: num(i.fiber), confidence: i.confidence || 'media', estimated: true })),
    notes: j.notes || '',
  };
}
