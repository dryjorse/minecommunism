import { useState, type ReactNode } from 'react';
import { changeGathered } from '../api/actions';
import type { Item } from '../api/types';
import { STACK, clampInt } from '../lib/game';

/** − [count] + ; `change` gets a function of the count on screen, so fast clicks add up. */
export function Counter({ value, max, label, change, compact = false, children }: {
  value: number;
  max?: number;
  label: string;
  change: (f: (current: number) => number) => void;
  compact?: boolean;
  children?: ReactNode;
}) {
  const [text, setText] = useState<string | null>(null); // while typing
  const commitText = () => {
    if (text !== null && clampInt(text) !== value) change(() => clampInt(text));
    setText(null);
  };
  return (
    <div className={compact ? 'stepper compact' : 'stepper'}>
      <button type="button" className="step" aria-label="Минус один" onClick={() => change(v => v - 1)} disabled={value <= 0}>−</button>
      <input
        type="number"
        min={0}
        inputMode="numeric"
        aria-label={label}
        value={text ?? value}
        onChange={e => setText(e.target.value)}
        onFocus={e => e.target.select()}
        onBlur={commitText}
        onKeyDown={e => e.key === 'Enter' && (e.target as HTMLInputElement).blur()}
      />
      <button type="button" className="step" aria-label="Плюс один" onClick={() => change(v => v + 1)} disabled={max !== undefined && value >= max}>+</button>
      {children}
    </div>
  );
}

/** `full` adds «+1 стак» and «Всё собрал»; the compact form (table rows) has a small «+ст». */
export function GatheredStepper({ item, full = false, change = f => changeGathered(item.id, f) }: {
  item: Item;
  full?: boolean;
  change?: (f: (current: number, item: Item) => number) => void;
}) {
  const add = (d: number) => change(g => g + d);
  return (
    <Counter value={item.gathered} label={`Собрано: ${item.resource}`} compact={!full} change={f => change(f)}>
      {full ? (
        <>
          <span className="of">/ {item.needed}</span>
          {!item.done && <button type="button" className="btn ghost sm" onClick={() => add(STACK)}>+1 стак</button>}
          {!item.done && item.gathered < item.needed && (
            <button type="button" className="btn ghost sm" onClick={() => change((_, i) => i.needed)}>Всё собрал</button>
          )}
        </>
      ) : (
        <button type="button" className="step wide" title="Плюс стак (64)" aria-label="Плюс стак" onClick={() => add(STACK)}>+ст</button>
      )}
    </Counter>
  );
}
