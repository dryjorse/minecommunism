import type { Recipe } from '../api/types';
import { knownNames, nameKey } from './resources';

export interface ImportRow { name: string; qty: number; unsure: boolean }
export type Parsed = { build: string; rows: ImportRow[] } | { error: string };

export const MAX_ROWS = 200;

/** What to send to a neural network together with the screenshot. */
export const importPrompt = (recipes: Recipe[]) => `На скриншоте список ресурсов для постройки в Minecraft. Перепиши его в JSON.

Ответь только JSON, без пояснений:
{"build":"Название постройки","items":[{"name":"Воронка","qty":5}]}

Правила:
1. name: русское название предмета из Minecraft. Если предмет есть в списке названий ниже, пиши точно как там.
2. qty: целое число в штуках. Стаки переведи в штуки: обычно 64, у предметов вроде табличек и жемчуга Края 16, у инструментов 1. Шалкер = 27 стаков.
3. Если есть колонки «всего» и «не хватает», бери «всего».
4. Перепиши все строки. Одинаковые предметы сложи.
5. Не раскладывай предметы на ингредиенты и ничего не добавляй от себя.
6. Если число или предмет плохо видно, добавь в строку "unsure": true.
7. Если названия постройки нет, оставь "build": "".

Названия на сайте: ${knownNames(recipes).join(', ')}.`;

function readJson(text: string): unknown {
  const t = text.replace(/[“”„«»]/g, '"').replace(/\u00a0/g, ' ');
  const cut = (s: string, open: string, close: string) => {
    const a = s.indexOf(open), b = s.lastIndexOf(close);
    return a >= 0 && b > a ? s.slice(a, b + 1) : '';
  };
  // as is first: the quote fix could break names that contain such quotes
  for (const s of [text, t]) {
    for (const part of [s, cut(s, '{', '}'), cut(s, '[', ']')]) {
      for (const v of [part, part.replace(/,(\s*[}\]])/g, '$1')]) {
        try { return JSON.parse(v); } catch { /* try the next reading */ }
      }
    }
  }
  return undefined;
}

const obj = (v: unknown) => (v && typeof v === 'object' ? (v as Record<string, unknown>) : {});

/** Reads the answer, even with text or ``` around it. Rows with a bad number stay with qty 0, to be fixed by hand. */
export function parseList(text: string): Parsed {
  const v = readJson(text);
  if (v === undefined || v === null || typeof v !== 'object') {
    return { error: /[{[]/.test(text) ? 'Ответ не читается: похоже, он скопирован не до конца. Скопируйте его целиком.' : 'Здесь нет списка в нужном формате. Попросите нейросеть ответить только JSON, как в промпте.' };
  }
  const list = Array.isArray(v) ? v : obj(v).items;
  if (!Array.isArray(list)) return { error: 'В ответе нет списка «items». Отправьте нейросети промпт ещё раз.' };
  const rows = new Map<string, ImportRow>();
  for (const x of list.map(obj)) {
    const name = typeof x.name === 'string' ? x.name.trim().slice(0, 60) : '';
    if (!name) continue;
    const raw = typeof x.qty === 'string' ? x.qty.replace(/\s/g, '') : x.qty;
    const n = raw === '' || raw === null ? NaN : Number(raw);
    const qty = Number.isFinite(n) && n > 0 && n <= 1e7 ? Math.ceil(n) : 0;
    const unsure = x.unsure === true || x.unsure === 'true' || !qty;
    const same = rows.get(nameKey(name));
    if (same) { same.qty += qty; same.unsure ||= unsure; } else rows.set(nameKey(name), { name, qty, unsure });
  }
  if (!rows.size) return { error: 'Список пуст: в нём нет ни одного предмета.' };
  if (rows.size > MAX_ROWS) return { error: `В списке ${rows.size} строк, а можно до ${MAX_ROWS}. Разделите его на части.` };
  const build = obj(v).build;
  return { build: typeof build === 'string' ? build.trim().slice(0, 80) : '', rows: [...rows.values()] };
}
