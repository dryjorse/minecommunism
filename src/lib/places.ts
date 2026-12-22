import RAW from '../../shared/places.json';
import { nameKey } from './resources';

/** Where things are gathered, in the order a player goes for them: easy and near first, rare and far last. */
export interface Place { id: string; name: string; hint: string; words: string[][] }
export const PLACES = RAW as Place[];
const OTHER = PLACES.length - 1;

/** Position of a thing: [place, order inside it]. Same rules as Places.java in the mod.
 *  A word matches at the start of any word of the name ("=" in front: only the whole name). The longest match wins, then the later place. */
function find(k: string): [number, number] {
  let best: [number, number] = [OTHER, 0], len = 0;
  PLACES.forEach((p, a) => p.words.forEach((same, b) => {
    for (const w of same) {
      const hit = w[0] === '=' ? k === w.slice(1) : ` ${k}`.includes(` ${w}`);
      const l = w[0] === '=' ? 99 : w.length;
      if (hit && l >= len) { best = [a, b]; len = l; }
    }
  }));
  return best;
}

/** `chosen`: nameKey → place id picked by the admin; within that place the thing goes last unless it belongs there anyway. */
export function placeOf(name: string, chosen: Record<string, string>): [number, number] {
  const k = nameKey(name).replace(/[()«»",/]/g, ' '), auto = find(k);
  const at = PLACES.findIndex(p => p.id === chosen[nameKey(name)]);
  return at === -1 || at === auto[0] ? auto : [at, 1000];
}

/** Lists split by place, in gathering order; empty places are left out. */
export function byPlace<T>(list: T[], nameOf: (x: T) => string, chosen: Record<string, string>): { place: Place; list: T[] }[] {
  const at = list.map(x => ({ x, n: nameOf(x), p: placeOf(nameOf(x), chosen) }));
  at.sort((a, b) => a.p[0] - b.p[0] || a.p[1] - b.p[1] || a.n.localeCompare(b.n, 'ru'));
  return PLACES.map((place, i) => ({ place, list: at.filter(y => y.p[0] === i).map(y => y.x) })).filter(g => g.list.length);
}
