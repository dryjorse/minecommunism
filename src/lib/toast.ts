import { useSyncExternalStore } from 'react';

export interface Toast {
  id: number;
  text: string;
  tone: 'ok' | 'error';
}

let toasts: Toast[] = [];
let seq = 0;
const subs = new Set<() => void>();
const emit = () => subs.forEach(f => f());

export function dismissToast(id: number) {
  toasts = toasts.filter(t => t.id !== id);
  emit();
}

function push(text: string, tone: Toast['tone']) {
  const id = ++seq;
  toasts = [...toasts.filter(t => t.text !== text), { id, text, tone }].slice(-4);
  emit();
  setTimeout(() => dismissToast(id), tone === 'error' ? 6000 : 3500);
}

export const toast = {
  ok: (text: string) => push(text, 'ok'),
  error: (text: string) => push(text, 'error'),
};

export const useToasts = () =>
  useSyncExternalStore(
    f => (subs.add(f), () => subs.delete(f)),
    () => toasts,
  );
