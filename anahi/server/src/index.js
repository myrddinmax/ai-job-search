import { config, aiEnabled } from './config.js';
import { openDb } from './db.js';
import { createApp } from './app.js';

const db = openDb();
const app = createApp(db);
app.listen(config.port, config.host, () => {
  console.log(`🌸 Anahí escuchando en http://${config.host}:${config.port}`);
  console.log(`   Base de datos: ${config.dbFile}`);
  console.log(`   IA: ${aiEnabled() ? `${config.ai.baseUrl} (${config.ai.model})` : 'no configurada (coach por reglas)'}`);
  console.log(`   MCP: ${config.publicUrl || '(definí PUBLIC_URL)'}/mcp`);
});
