// Configuración por variables de entorno (ver .env.example).
import { fileURLToPath } from 'node:url';
import path from 'node:path';
import fs from 'node:fs';
import crypto from 'node:crypto';

const here = path.dirname(fileURLToPath(import.meta.url));
export const ROOT = path.resolve(here, '..');
export const SHARED_DIR = process.env.ANAHI_SHARED_DIR || path.resolve(ROOT, '..', 'shared');

function loadDotEnv() {
  const f = path.join(ROOT, '.env');
  if (!fs.existsSync(f)) return;
  for (const line of fs.readFileSync(f, 'utf8').split(/\r?\n/)) {
    const m = line.match(/^\s*([A-Z0-9_]+)\s*=\s*(.*)\s*$/);
    if (m && process.env[m[1]] === undefined) process.env[m[1]] = m[2].replace(/^"(.*)"$/, '$1');
  }
}
loadDotEnv();

const dataDir = process.env.DATA_DIR || path.join(ROOT, 'data');

export const config = {
  port: Number(process.env.PORT || 8080),
  host: process.env.HOST || '0.0.0.0',
  dataDir,
  dbFile: process.env.DB_FILE || path.join(dataDir, 'anahi.db'),
  // URL pública (HTTPS) con la que ChatGPT llega al servidor. Necesaria para OAuth/MCP.
  publicUrl: (process.env.PUBLIC_URL || '').replace(/\/$/, ''),
  // Proveedor de IA compatible con la API de OpenAI (OpenAI, Ollama, LM Studio, OpenRouter, Groq...).
  ai: {
    baseUrl: (process.env.AI_BASE_URL || 'https://api.openai.com/v1').replace(/\/$/, ''),
    apiKey: process.env.AI_API_KEY || process.env.OPENAI_API_KEY || '',
    model: process.env.AI_MODEL || 'gpt-4.1-mini',
    visionModel: process.env.AI_VISION_MODEL || process.env.AI_MODEL || 'gpt-4.1-mini',
    timeoutMs: Number(process.env.AI_TIMEOUT_MS || 60000),
  },
  allowRegistration: process.env.ALLOW_REGISTRATION !== 'false',
  defaultTimezone: process.env.DEFAULT_TZ || 'America/Asuncion',
  offEnabled: process.env.OPEN_FOOD_FACTS !== 'false',
};

export function aiEnabled() {
  return Boolean(config.ai.apiKey) || /localhost|127\.0\.0\.1|ollama|:11434/.test(config.ai.baseUrl);
}

export function newId() {
  return crypto.randomUUID();
}
