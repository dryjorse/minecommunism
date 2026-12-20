import { useMemo } from 'react';
import { useAppState } from './store';
import type { AppState, Build, Item, Player } from './types';

export interface Data extends AppState {
  playerById: Map<string, Player>;
  buildById: Map<string, Build>;
  isAdmin: boolean;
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
    return {
      ...s,
      playerById,
      buildById,
      isAdmin,
      ownerOf,
      canProgress: i => !!s.me && !!ownerOf(i) && (isAdmin || ownerOf(i) === s.me.id),
    };
  }, [s]);
  return { query, data };
}
