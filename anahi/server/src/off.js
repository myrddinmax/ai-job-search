// Open Food Facts (gratuito, datos abiertos ODbL). https://world.openfoodfacts.org
export async function lookupBarcode(barcode) {
  const code = String(barcode || '').replace(/\D/g, '');
  if (code.length < 6) return { found: false, error: 'Código inválido' };
  try {
    const r = await fetch(`https://world.openfoodfacts.org/api/v2/product/${code}.json?fields=product_name,brands,nutriments,serving_size,serving_quantity`, {
      headers: { 'User-Agent': 'Anahi/1.0 (app de bienestar; open source)' }, signal: AbortSignal.timeout(10000),
    });
    if (!r.ok) return { found: false, error: `HTTP ${r.status}` };
    const j = await r.json();
    if (j.status !== 1 || !j.product) return { found: false };
    const n = j.product.nutriments || {};
    const kcal = n['energy-kcal_100g'] ?? (n.energy_100g ? n.energy_100g / 4.184 : null);
    return {
      found: true, barcode: code, name: [j.product.product_name, j.product.brands].filter(Boolean).join(' — ') || `Producto ${code}`,
      per100: { kcal: round(kcal), protein: round(n.proteins_100g), carbs: round(n.carbohydrates_100g), fat: round(n.fat_100g), fiber: round(n.fiber_100g) },
      servingGrams: Number(j.product.serving_quantity) || null, source: 'Open Food Facts',
    };
  } catch (e) {
    return { found: false, error: 'No se pudo consultar Open Food Facts: ' + e.message };
  }
}
const round = (v) => (v == null || isNaN(v) ? 0 : Math.round(Number(v) * 10) / 10);
