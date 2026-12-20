import { QueryClient, useQuery } from '@tanstack/react-query';
import { useEffect, useSyncExternalStore } from 'react';
import { ApiError, request } from './http';
import type { AppState } from './types';

/*
 * How state stays instant and consistent:
 * - `lastServer` is the newest state the server confirmed (highest version `v`).
 * - Each action in flight registers an optimistic op (state => state). What the page shows is
 *   lastServer with every pending op applied on top, so a click shows at once.
 * - When the server answers, the op is dropped and its returned state becomes lastServer; any
 *   still-pending ops are re-applied, so nothing flickers back. On an error the op is dropped,
 *   which rolls the change back by itself.
 * - Live updates: the server pushes the new version over SSE; if it is newer, we refetch.
 */

export const STATE_KEY = ['state'] as const;

export const queryClient = new QueryClient({
  defaultOptions: {
    queries: { retry: 2, staleTime: 30_000, refetchOnWindowFocus: true, refetchOnReconnect: true },
  },
});

export type Op = (s: AppState) => AppState;

const pending = new Map<number, Op>();
let opSeq = 0;
let lastServer: AppState | null = null;

const withPending = (s: AppState) => [...pending.values()].reduce((acc, op) => op(acc), s);
const publish = () => {
  if (lastServer) queryClient.setQueryData(STATE_KEY, withPending(lastServer));
};

/** Take a state from the server unless an even newer one is already known. */
export function acceptServer(s: AppState) {
  if (!lastServer || s.v >= lastServer.v) lastServer = s;
  publish();
}

export function addPending(op: Op): number {
  const id = ++opSeq;
  pending.set(id, op);
  publish();
  return id;
}
export function replacePending(id: number, op: Op) {
  pending.set(id, op);
  publish();
}
export function dropPending(id: number) {
  pending.delete(id);
  publish();
}

/** Run a write: show `optimistic` at once, then settle on what the server returns. */
export async function runAction<T extends AppState>(request: () => Promise<T>, optimistic?: Op): Promise<T> {
  const id = optimistic ? addPending(optimistic) : null;
  try {
    const s = await request();
    if (id !== null) pending.delete(id);
    acceptServer(s);
    return s;
  } catch (e) {
    if (id !== null) dropPending(id);
    onActionError(e);
    throw e;
  }
}

/** A 401 means the session ended (logged out elsewhere, password reset): reload who we are. */
export function onActionError(e: unknown) {
  if (e instanceof ApiError && e.status === 401) void queryClient.invalidateQueries({ queryKey: STATE_KEY });
}

async function fetchState(): Promise<AppState> {
  const s = await request<AppState>('GET', '/api/state');
  if (!lastServer || s.v >= lastServer.v || s.me?.id !== lastServer.me?.id) lastServer = s;
  return withPending(lastServer);
}

export function useAppState() {
  return useQuery({ queryKey: STATE_KEY, queryFn: fetchState });
}

// ---------- live connection (Server-Sent Events)

type Live = 'connecting' | 'online' | 'offline';
let live: Live = 'connecting';
const liveSubs = new Set<() => void>();
const setLive = (v: Live) => {
  if (live !== v) {
    live = v;
    liveSubs.forEach(f => f());
  }
};
export const useLiveStatus = () =>
  useSyncExternalStore(
    f => (liveSubs.add(f), () => liveSubs.delete(f)),
    () => live,
  );

/** Keep one EventSource open while the app is mounted; the browser reconnects by itself. */
export function useLiveUpdates() {
  useEffect(() => {
    const es = new EventSource('/api/events');
    es.addEventListener('v', e => {
      setLive('online');
      const v = Number((e as MessageEvent<string>).data);
      if (!lastServer || v > lastServer.v) void queryClient.invalidateQueries({ queryKey: STATE_KEY });
    });
    es.onopen = () => setLive('online');
    es.onerror = () => setLive(es.readyState === EventSource.CLOSED ? 'offline' : 'connecting');
    return () => es.close();
  }, []);
}
