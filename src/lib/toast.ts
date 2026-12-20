import { useSyncExternalStore } from 'react';

export interface Toast {
  id: number;
  text: string;
  tone: 'ok' | 'error';
  action?: { label: string; run: () => void };
}

let toasts: Toast[] = [];
let seq = 0;
const subs = new Set<() => void>();
const emit = () => subs.forEach(f => f());

export function dismissToast(id: number) {
  toasts = toasts.filter(t => t.id !== id);
  emit();
}

function push(text: string, tone: Toast['tone'], action?: Toast['action'], ms?: number) {
  const id = ++seq;
  toasts = [...toasts.filter(t => t.text !== text), { id, text, tone, action }].slice(-4);
  emit();
  setTimeout(() => dismissToast(id), ms ?? (tone === 'error' ? 6000 : 3500));
}

export const toast = {
  ok: (text: string) => push(text, 'ok'),
  error: (text: string) => push(text, 'error'),
  /** a message with an «Отменить» button, shown for 15 s */
  undo: (text: string, run: () => void) => push(text, 'ok', { label: 'Отменить', run }, 15000),
};

export const useToasts = () =>
  useSyncExternalStore(
    f => (subs.add(f), () => subs.delete(f)),
    () => toasts,
  );
