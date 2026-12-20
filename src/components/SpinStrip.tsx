import { useEffect, useLayoutEffect, useMemo, useRef, useState, type CSSProperties } from 'react';
import type { Colony } from '../api/types';

const CARD = 132; // card width + gap, px — keep in sync with .spin-card in styles.css
const LAP = 7; // how many times the colonies repeat before the landing card
const DURATION = 3800;

/**
 * Case-opening style strip: cards of all colonies scroll past and the strip slows to a stop on `target`.
 * The server has already decided; this only shows the answer. Calls onDone when it stops.
 */
export function SpinStrip({ colonies, target, onDone }: { colonies: Colony[]; target: string; onDone: () => void }) {
  const box = useRef<HTMLDivElement>(null);
  const [x, setX] = useState(0);
  const [moving, setMoving] = useState(false);
  const reduced = useMemo(() => window.matchMedia('(prefers-reduced-motion: reduce)').matches, []);

  // random order per spin so the landing position does not hint at anything
  const cards = useMemo(() => {
    const out: Colony[] = [];
    for (let k = 0; k < LAP + 2; k++) {
      const lap = [...colonies];
      for (let i = lap.length - 1; i > 0; i--) { const j = Math.floor(Math.random() * (i + 1)); [lap[i], lap[j]] = [lap[j], lap[i]]; }
      out.push(...lap);
    }
    return out;
  }, [colonies]);
  const landing = useMemo(() => {
    const from = LAP * colonies.length;
    const at = cards.findIndex((c, i) => i >= from && c.id === target);
    return at === -1 ? from : at;
  }, [cards, colonies.length, target]);

  useLayoutEffect(() => {
    const w = box.current?.clientWidth ?? 0;
    // stop somewhere inside the card, not always dead centre
    const jitter = (Math.random() - 0.5) * (CARD - 40);
    const end = w / 2 - (landing * CARD + CARD / 2) + jitter;
    const id = requestAnimationFrame(() => { setMoving(true); setX(end); });
    return () => cancelAnimationFrame(id);
  }, [landing]);

  // a fresh onDone on every parent render must not restart the timer
  const done = useRef(onDone);
  done.current = onDone;
  useEffect(() => {
    const t = setTimeout(() => done.current(), (reduced ? 600 : DURATION) + 250);
    return () => clearTimeout(t);
  }, [reduced]);

  return (
    <div className="spin-box" ref={box} aria-hidden="true">
      <div
        className="spin-track"
        style={{
          transform: `translateX(${x}px)`,
          transition: moving ? `transform ${reduced ? 600 : DURATION}ms cubic-bezier(.08,.72,.16,1)` : 'none',
        }}
      >
        {cards.map((c, i) => (
          <div key={i} className="spin-card" style={{ '--c': c.color } as CSSProperties}>
            <span className="spin-flag" />
            {c.name}
          </div>
        ))}
      </div>
      <div className="spin-marker" />
    </div>
  );
}
