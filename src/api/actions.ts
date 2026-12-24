import { mergeShares, spread, tempId } from '../lib/game';
import { toast } from '../lib/toast';
import { request } from './http';
import { acceptServer, addPending, dropPending, onActionError, queryClient, replacePending, runAction, STATE_KEY, type Op } from './store';
import type { ActionResult, Amount, AppState, Build, Goal, Item, Colony, Recipe } from './types';

const enc = encodeURIComponent;
const post = (url: string, body?: unknown) => () => request<ActionResult>('POST', url, body);
const patch = (url: string, body: unknown) => () => request<ActionResult>('PATCH', url, body);
const del = (url: string) => () => request<ActionResult>('DELETE', url);

const mapItem = (s: AppState, id: string, f: (i: Item) => Item): AppState => ({
  ...s,
  items: s.items.map(i => (i.id === id ? f(i) : i)),
});
const mapBuild = (s: AppState, id: string, f: (b: Build) => Build): AppState => ({
  ...s,
  builds: s.builds.map(b => (b.id === id ? f(b) : b)),
});

/** Await an action; show its error (and an optional success message) as a toast. */
export async function perform<T>(p: Promise<T>, ok?: string | ((r: T) => string | undefined)): Promise<T | undefined> {
  try {
    const r = await p;
    const msg = typeof ok === 'function' ? ok(r) : ok;
    if (msg) toast.ok(msg);
    return r;
  } catch (e) {
    toast.error(e instanceof Error ? e.message : String(e));
    return undefined;
  }
}

/** Run an admin action that returns an undo token and offer «Отменить» for 15 s. */
export const withUndo = (buildId: string, p: Promise<ActionResult>, message: (r: ActionResult) => string) => offerUndo(p, message, t => undoBuild(buildId, t));
async function offerUndo(p: Promise<ActionResult>, message: (r: ActionResult) => string, undo: (token: string) => Promise<unknown>) {
  const r = await perform(p);
  if (r?.undo) {
    const token = r.undo;
    toast.undo(message(r), () => void perform(undo(token), 'Отменено'));
  } else if (r) toast.ok(message(r));
  return r;
}

// ---------- account
export const login = (name: string, password: string) =>
  runAction(post('/api/login', { name, password }));
export const register = (name: string, password: string, invite?: string) =>
  runAction(post('/api/register', { name, password, invite }));
export const logout = () => runAction(post('/api/logout'));
export const changePassword = (oldPassword: string, newPassword: string) =>
  runAction(post('/api/password', { oldPassword, newPassword }));

// ---------- builds (admin)
export function addBuild(name: string, desc: string, colonyId: string) {
  const b: Build = { id: tempId(), name: name.trim(), desc: desc.trim(), created: Date.now(), members: [], colonyId, goals: [], craft: { steps: [], roots: [], stale: false } };
  return runAction(post('/api/builds', { name, desc, colonyId }), s => ({ ...s, builds: [...s.builds, b] }));
}
export const editBuild = (id: string, p: Partial<Pick<Build, 'name' | 'desc' | 'colonyId' | 'off'>>) =>
  runAction(patch(`/api/builds/${enc(id)}`, p), s => mapBuild(s, id, b => ({ ...b, ...p })));
export const deleteBuild = (id: string) =>
  runAction(del(`/api/builds/${enc(id)}`), s => ({
    ...s,
    builds: s.builds.filter(b => b.id !== id),
    items: s.items.filter(i => i.buildId !== id),
  }));
/** 'free': hand out free shares; 'all': also re-deal every untouched share. */
export const distribute = (buildId: string, mode: 'free' | 'all') => runAction(post(`/api/builds/${enc(buildId)}/auto`, { mode }));
export const undoBuild = (buildId: string, token: string) => runAction(post(`/api/builds/${enc(buildId)}/undo`, { token }));
export const addMember = (buildId: string, playerId: string) =>
  runAction(post(`/api/builds/${enc(buildId)}/members`, { playerId }), s =>
    mapBuild(s, buildId, b => ({ ...b, members: b.members.includes(playerId) ? b.members : [...b.members, playerId] })),
  );
export const removeMember = (buildId: string, playerId: string) =>
  runAction(del(`/api/builds/${enc(buildId)}/members/${enc(playerId)}`), s => ({
    ...mapBuild(s, buildId, b => ({ ...b, members: b.members.filter(m => m !== playerId) })),
    items: s.items.map(i => (i.buildId === buildId && i.assignee === playerId && !i.done ? { ...i, assignee: '' } : i)),
  }));
export const carveItem = (id: string, amount: number, assignee: string) =>
  runAction(post(`/api/items/${enc(id)}/carve`, { amount, assignee }));

/** Paste a whole list. 'replace' sets the amount of the things listed, others stay as they are. */
export const importList = (buildId: string, items: Amount[], mode: 'add' | 'replace') => runAction(post(`/api/builds/${enc(buildId)}/import`, { items, mode }));
export const addBuildFromList = (name: string, desc: string, colonyId: string, items: Amount[]) =>
  runAction(post('/api/builds', { name, desc, colonyId, items }));

// ---------- crafting: the server does the maths, so nothing is guessed on screen first
export const addGoal = (buildId: string, name: string, qty: number, assignee = '') => runAction(post(`/api/builds/${enc(buildId)}/goals`, { name, qty, assignee }));
export const editGoal = (buildId: string, goalId: string, p: { qty?: number; name?: string }) => runAction(patch(`/api/builds/${enc(buildId)}/goals/${enc(goalId)}`, p));
export const deleteGoal = (buildId: string, goalId: string) => runAction(del(`/api/builds/${enc(buildId)}/goals/${enc(goalId)}`));
export const recalcBuild = (buildId: string) => runAction(post(`/api/builds/${enc(buildId)}/recalc`));
/** Break a resource of this build down by its recipe; with `recipe` (admin) that recipe is saved first. */
export const expandResource = (buildId: string, resource: string, recipe?: Omit<Recipe, 'id' | 'name'>) =>
  runAction(post(`/api/builds/${enc(buildId)}/expand`, { resource, ...recipe }));
export const saveRecipe = (r: Omit<Recipe, 'id'>, id?: string) => runAction(id ? patch(`/api/recipes/${enc(id)}`, r) : post('/api/recipes', r));
/** A recipe change recounts every build it touches; say so and offer to take it back. */
export const withRecipeUndo = (p: Promise<ActionResult>, done: string) =>
  offerUndo(p, r => done + (r.recounted ? `, пересчитано построек: ${r.recounted}` : ''), token => runAction(post('/api/recipes/undo', { token })));
export const deleteRecipe = (id: string) => runAction(del(`/api/recipes/${enc(id)}`), s => ({ ...s, recipes: s.recipes.filter(r => r.id !== id) }));

// ---------- items
export const assignItem = (id: string, assignee: string) =>
  runAction(patch(`/api/items/${enc(id)}`, { assignee }), s => mapItem(s, id, i => ({ ...i, assignee })));
export const splitItem = (id: string) => runAction(post(`/api/items/${enc(id)}/split`));
export function takeItem(id: string, me: string) {
  return runAction(post(`/api/items/${enc(id)}/take`), s => {
    const it = s.items.find(i => i.id === id);
    const s2 = mapItem(s, id, i => ({ ...i, assignee: me }));
    return it ? mapBuild(s2, it.buildId, b => ({ ...b, members: b.members.includes(me) ? b.members : [...b.members, me] })) : s2;
  });
}

export const setDone = (id: string, done: boolean) =>
  runAction(patch(`/api/items/${enc(id)}/progress`, { done }), s =>
    mapItem(s, id, i => ({ ...i, done, gathered: done ? Math.max(i.gathered, i.needed) : i.gathered })),
  );

/*
 * Counts (gathered, crafted): every click shows at once (a pending op), but only one request goes out,
 * half a second after the last change. Unsent counts are flushed when the page is hidden.
 */
interface Draft { op: number; timer: ReturnType<typeof setTimeout>; url: string; body: unknown }
const drafts = new Map<string, Draft>();
const DRAFT_DELAY = 500;

function draft(url: string, body: unknown, op: Op) {
  const d = drafts.get(url);
  const timer = setTimeout(() => void commitDraft(url), DRAFT_DELAY);
  if (d) {
    clearTimeout(d.timer);
    replacePending(d.op, op);
    d.body = body;
    d.timer = timer;
  } else drafts.set(url, { op: addPending(op), timer, url, body });
}

const shown = () => queryClient.getQueryData<AppState>(STATE_KEY);

/** Change the gathered count from what is on screen right now (so fast clicks never use a stale value). */
export function changeGathered(id: string, f: (current: number, item: Item) => number) {
  const it = shown()?.items.find(i => i.id === id);
  if (!it) return;
  const gathered = Math.max(0, Math.round(f(it.gathered, it)));
  draft(`/api/items/${enc(id)}/progress`, { gathered }, s => mapItem(s, id, i => ({ ...i, gathered })));
}

/** Several shares shown as one task: change the total, then spread it back over them. */
export function changeGatheredTogether(ids: string[], f: (current: number, merged: Item) => number) {
  const all = shown()?.items ?? [];
  const shares = ids.flatMap(id => all.filter(i => i.id === id));
  if (!shares.length) return;
  const merged = mergeShares(shares);
  spread(Math.max(0, Math.round(f(merged.gathered, merged))), shares).forEach((v, k) => {
    if (v !== shares[k].gathered) changeGathered(shares[k].id, () => v);
  });
}

/** The same for crafted things; never more than needed. */
export function changeMade(buildId: string, goalId: string, f: (current: number, goal: Goal) => number) {
  const g = shown()?.builds.find(b => b.id === buildId)?.goals.find(x => x.id === goalId);
  if (!g) return;
  const made = Math.min(g.qty, Math.max(0, Math.round(f(g.made, g))));
  draft(`/api/builds/${enc(buildId)}/goals/${enc(goalId)}/made`, { made }, s =>
    mapBuild(s, buildId, b => ({ ...b, goals: b.goals.map(x => (x.id === goalId ? { ...x, made } : x)) })),
  );
}

async function commitDraft(url: string) {
  const d = drafts.get(url);
  if (!d) return;
  drafts.delete(url);
  try {
    const s = await request<ActionResult>('PATCH', url, d.body);
    dropPending(d.op);
    acceptServer(s);
  } catch (e) {
    dropPending(d.op);
    onActionError(e);
    toast.error(e instanceof Error ? e.message : String(e));
  }
}

if (typeof window !== 'undefined') {
  window.addEventListener('pagehide', () => {
    for (const d of drafts.values()) {
      clearTimeout(d.timer);
      void request('PATCH', d.url, d.body, { keepalive: true }).catch(() => {});
    }
    drafts.clear();
  });
}

// ---------- icons (admin): one picture per thing, the same everywhere; '' removes it
export const saveIcon = (name: string, png: string) => runAction(post('/api/icons', { name, png }));

/** Where a thing is gathered, for all builds; '' = decided by its name. */
export const setPlace = (name: string, place: string) => runAction(post('/api/places', { name, place }));

// ---------- players (admin)
export const deletePlayer = (id: string) =>
  runAction(del(`/api/players/${enc(id)}`), s => ({
    ...s,
    players: s.players.filter(p => p.id !== id),
    items: s.items.map(i => (i.assignee === id ? { ...i, assignee: '' } : i)),
  }));
export const resetPassword = (id: string, password: string) =>
  runAction(post(`/api/players/${enc(id)}/password`, { password }));
/** The next computer that opens the mod with this nick becomes theirs. */
export const resetDevice = (id: string) => runAction(del(`/api/players/${enc(id)}/device`));

// ---------- colonies
const mapColonies = (s: AppState, f: (c: Colony) => Colony): AppState => ({ ...s, colonies: s.colonies.map(f) });
const without = (c: Colony, pid: string): Colony => (c.members.includes(pid) ? { ...c, owner: c.owner === pid ? '' : c.owner, members: c.members.filter(m => m !== pid) } : c);

/** The server picks the colony; no optimistic guess, the roulette shows the answer. */
export const spinColony = () => runAction(post('/api/colonies/spin'));
export const addColony = (name: string, color: string) => runAction(post('/api/colonies', { name, color }));
export const editColony = (id: string, p: Partial<Pick<Colony, 'name' | 'color' | 'owner'>>) =>
  runAction(patch(`/api/colonies/${enc(id)}`, p), s => mapColonies(s, c => (c.id === id ? { ...c, ...p } : c)));
export const deleteColony = (id: string) =>
  runAction(del(`/api/colonies/${enc(id)}`), s => ({ ...s, colonies: s.colonies.filter(c => c.id !== id) }));
export const moveToColony = (playerId: string, colonyId: string) =>
  runAction(post('/api/colonies/move', { playerId, colonyId }), s =>
    mapColonies(s, c => {
      const c2 = without(c, playerId);
      return c.id === colonyId ? { ...c2, members: [...c2.members, playerId] } : c2;
    }),
  );
export const resetColonyPlayer = (playerId: string) =>
  runAction(post('/api/colonies/reset', { playerId }), s => mapColonies(s, c => without(c, playerId)));
export const resetColonies = () => runAction(post('/api/colonies/reset', {}), s => mapColonies(s, c => ({ ...c, owner: '', members: [] })));
export const undoColonies = (token: string) => runAction(post('/api/colonies/undo', { token }));
export const unlinkColony = (id: string) => runAction(post(`/api/colonies/${enc(id)}/unlink`));
export const acceptRequest = (id: string, colonyId: string, color: string) => runAction(post(`/api/requests/${enc(id)}/accept`, { colonyId, color }));
export const ignoreRequest = (id: string, ignored: boolean) => runAction(patch(`/api/requests/${enc(id)}`, { ignored }));
export const fillColonies = () => runAction(post('/api/colonies/fill'));
