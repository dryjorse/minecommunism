import RAW from '../../shared/resources.json';
import type { Recipe } from '../api/types';

/** [name, colour, weight]: weight = how hard it is to get, used for fair auto-distribution. */
type Preset = [string, string, number];
const LIST = RAW as unknown as Preset[];

const lc = (s: string) => s.trim().toLowerCase();

const RESOURCE_NAMES = LIST.map(r => r[0]);

/** How names are compared, same as on the server. */
export const nameKey = (s: string) => lc(s).replace(/ё/g, 'е');

/** Every name the site knows: raw resources, crafted things and their ingredients. */
export const knownNames = (recipes: Recipe[]) =>
  [...new Set([...RESOURCE_NAMES, ...recipes.flatMap(r => [r.name, ...r.from.map(f => f.name)])])].sort((a, b) => a.localeCompare(b, 'ru'));

/** Exact match, or the longest preset the name starts with ("Земля (временные блоки)" → "Земля"). */
export function preset(name: string): Preset | undefined {
  const s = lc(name);
  return (
    LIST.find(r => lc(r[0]) === s) ??
    LIST.filter(r => s.startsWith(lc(r[0]))).sort((a, b) => b[0].length - a[0].length)[0]
  );
}

/** "булыжник" → "Булыжник" when it is a known resource. */
export const canonical = (name: string) => LIST.find(r => lc(r[0]) === lc(name))?.[0] ?? name.trim();

export const hue = (s: string) => {
  let h = 0;
  for (const c of s) h = (h * 31 + c.charCodeAt(0)) % 360;
  return h;
};

export const resourceColor = (name: string) => preset(name)?.[1] ?? `hsl(${hue(name)} 42% 52%)`;
export const playerColor = (name: string) => `hsl(${hue(name)} 55% 42%)`;
