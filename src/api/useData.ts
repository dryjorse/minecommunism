import { useMemo } from 'react';
import { useAppState } from './store';
import type { AppState, Build, Colony, Item, Player } from './types';

export interface Data extends AppState {
  playerById: Map<string, Player>;
  buildById: Map<string, Build>;
  isAdmin: boolean;
  colonyById: Map<string, Colony>;
  /** the colony the viewer owns */
  myColony: Colony | undefined;
  /** the admin, or the owner of the build's colony; the server checks the same */
  canManage: (buildId: string) => boolean;
  /** may the viewer mark crafted things: who manages the build, and its members */
  canMark: (b: Build) => boolean;
  /** may this player see the build and hold its shares; whoever manages it can make anyone else a helper */
  eligible: (b: Build, playerId: string) => boolean;
  /** shares of active builds: what counts as tasks */
  tasks: Item[];
  /** the item's player id, '' if free or the player was removed */
  ownerOf: (i: Item) => string;
  /** may the viewer change gathered/done on this item */
  canProgress: (i: Item) => boolean;
}

export function useData() {
  const query = useAppState();
  const s = query.data;
  const data = useMemo<Data | undefined>(() => {
    if (!s) return undefined;
    const playerById = new Map(s.players.map(p => [p.id, p]));
    const buildById = new Map(s.builds.map(b => [b.id, b]));
    const ownerOf = (i: Item) => (i.assignee && playerById.has(i.assignee) ? i.assignee : '');
    const isAdmin = !!s.me?.admin;
    const colonyById = new Map(s.colonies.map(c => [c.id, c]));
    const myColony = s.me ? s.colonies.find(c => c.owner === s.me!.id) : undefined;
    const canManage = (id: string) => isAdmin || (!!myColony && buildById.get(id)?.colonyId === myColony.id);
    return {
      ...s,
      playerById,
      buildById,
      isAdmin,
      colonyById,
      myColony,
      canManage,
      tasks: s.items.filter(i => !buildById.get(i.buildId)?.off),
      canMark: b => !!s.me && !b.off && (canManage(b.id) || b.members.includes(s.me.id)),
      eligible: (b, pid) => !b.colonyId || !!colonyById.get(b.colonyId)?.members.includes(pid) || !!b.helpers?.includes(pid),
      ownerOf,
      canProgress: i => !!s.me && !buildById.get(i.buildId)?.off && !!ownerOf(i) && (canManage(i.buildId) || ownerOf(i) === s.me.id),
    };
  }, [s]);
  return { query, data };
}
