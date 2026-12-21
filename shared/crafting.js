'use strict';
// Crafting maths, no state: recipes are [{ id, name, out, from: [{ name, qty }] }], one recipe per thing.
const CAP = 1e12; // keeps absurd chains from turning into Infinity
const key = s => String(s || '').trim().toLowerCase().replace(/ё/g, 'е');
const index = recipes => new Map(recipes.map(r => [key(r.name), r]));

/** Names on a loop reachable from `name`, or null. */
function findCycle(recipes, name) {
  const by = index(recipes), done = new Set(), path = [];
  const walk = n => {
    const k = key(n), at = path.findIndex(x => key(x) === k);
    if (at !== -1) return [...path.slice(at), n];
    const r = by.get(k);
    if (done.has(k) || !r) return null;
    path.push(r.name);
    for (const f of r.from) { const c = walk(f.name); if (c) return c; }
    path.pop(); done.add(k);
    return null;
  };
  return walk(name);
}

/**
 * Break goals [{ name, qty }] down to things without a recipe.
 * Each thing is handled only after everything that uses it, so its whole demand is summed first and rounded up once.
 */
function breakdown(recipes, goals) {
  const by = index(recipes), seen = new Set(), order = [], names = new Map(), need = new Map();
  const visit = n => {
    const k = key(n);
    if (seen.has(k)) return;
    seen.add(k);
    const r = by.get(k);
    names.set(k, r ? r.name : n);
    if (r) for (const f of r.from) visit(f.name);
    order.push(k);
  };
  const add = (n, q) => need.set(key(n), Math.min(CAP, (need.get(key(n)) || 0) + q));
  for (const g of goals) { visit(g.name); add(g.name, g.qty); }
  const steps = [], roots = [];
  for (const k of order.reverse()) {
    const r = by.get(k), qty = need.get(k) || 0;
    if (!r) { roots.push({ name: names.get(k), qty }); continue; }
    const crafts = Math.ceil(qty / r.out);
    const from = r.from.map(f => ({ name: f.name, qty: Math.min(CAP, f.qty * crafts) }));
    for (const f of from) add(f.name, f.qty);
    steps.push({ name: r.name, qty, made: crafts * r.out, from });
  }
  return { steps, roots };
}

module.exports = { key, findCycle, breakdown };
