import type { Build, Item } from '../api/types';

export const STACK = 64;

/** 97 → "1 ст. + 33", 40 → "40 шт." */
export function stacks(n: number): string {
  const v = Math.max(0, Math.round(n || 0));
  if (v < STACK) return `${v} шт.`;
  const s = Math.floor(v / STACK), r = v % STACK;
  return `${s} ст.${r ? ` + ${r}` : ''}`;
}

export const clampInt = (v: unknown) => Math.max(0, Math.round(Number(v) || 0));

/** Counted towards progress: all of it once handed in, otherwise what is gathered (up to the need). */
export const gotOf = (i: Item) => (i.done ? i.needed : Math.min(i.needed, i.gathered));

/** Spread a total over shares: each is filled up to its need, the last one takes whatever is left. */
export function spread(total: number, shares: Item[]): number[] {
  let left = Math.max(0, total);
  return shares.map((s, k) => {
    const v = k === shares.length - 1 ? left : Math.min(left, s.needed);
    left -= v;
    return v;
  });
}

/** One task out of several shares of the same resource (they are stored apart, shown as one). */
export function mergeShares(shares: Item[]): Item {
  return {
    ...shares[0],
    needed: shares.reduce((a, i) => a + i.needed, 0),
    gathered: shares.reduce((a, i) => a + i.gathered, 0),
    done: shares.every(i => i.done),
  };
}

export function progressOf(items: Item[]): number {
  let need = 0, got = 0;
  for (const i of items) {
    need += i.needed;
    got += gotOf(i);
  }
  return need ? got / need : 0;
}

export const leftOf = (items: Item[]) =>
  items.reduce((a, i) => a + (i.done ? 0 : Math.max(0, i.needed - i.gathered)), 0);

export type Tone = 'ok' | 'mid' | 'no';
export function statusOf(i: Item, assigned: boolean): { label: string; tone: Tone } {
  if (!assigned) return { label: 'Свободно', tone: 'no' };
  if (i.done) return { label: 'Сдано', tone: 'ok' };
  if (i.needed && i.gathered >= i.needed) return { label: 'Собрано, сдать', tone: 'mid' };
  return i.gathered > 0 ? { label: 'Собираю', tone: 'mid' } : { label: 'Не начато', tone: 'no' };
}

export const byCreated = <T extends { created: number }>(a: T, b: T) => a.created - b.created;
export const byName = <T extends { name: string }>(a: T, b: T) => a.name.localeCompare(b.name, 'ru');

/** Items created optimistically carry a temporary id until the server confirms them. */
export const isTemp = (id: string) => id.startsWith('tmp-');
export const tempId = () => `tmp-${Date.now().toString(36)}${Math.random().toString(36).slice(2, 6)}`;

/** The game leads this build's list: nobody edits it by hand. */
export const byGame = (b: Build) => !!b.game && !b.game.end;
export const GAME_END = { done: 'Построено', cancel: 'Отменено', gone: 'Заказ закрыт' } as const;
/** «14:32», or «23.12, 14:32» for another day */
export function clock(t: number): string {
  const d = new Date(t), time = d.toLocaleTimeString('ru', { hour: '2-digit', minute: '2-digit' });
  return d.toDateString() === new Date().toDateString() ? time : `${d.toLocaleDateString('ru', { day: '2-digit', month: '2-digit' })}, ${time}`;
}

export const pct = (p: number) => `${Math.round(p * 100)}%`;

/** plural(5, ['ресурс', 'ресурса', 'ресурсов']) → 'ресурсов' */
export function plural(n: number, [one, few, many]: [string, string, string]): string {
  const m10 = n % 10, m100 = n % 100;
  if (m10 === 1 && m100 !== 11) return one;
  if (m10 >= 2 && m10 <= 4 && (m100 < 12 || m100 > 14)) return few;
  return many;
}
