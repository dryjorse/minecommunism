import { useState } from 'react';
import { changeGathered } from '../api/actions';
import type { Item } from '../api/types';
import { STACK, clampInt } from '../lib/game';

/**
 * − [count] + : every change shows at once, one request goes out after a short pause.
 * `full` adds «+1 стак» and «Всё собрал»; the compact form (table rows) has a small «+ст».
 */
export function GatheredStepper({ item, full = false }: { item: Item; full?: boolean }) {
  const [text, setText] = useState<string | null>(null); // while typing
  const add = (d: number) => changeGathered(item.id, g => g + d);
  const commitText = () => {
    if (text !== null && clampInt(text) !== item.gathered) changeGathered(item.id, () => clampInt(text));
    setText(null);
  };
  return (
    <div className={full ? 'stepper' : 'stepper compact'}>
      <button type="button" className="step" aria-label="Минус один" onClick={() => add(-1)} disabled={item.gathered <= 0}>−</button>
      <input
        type="number"
        min={0}
        inputMode="numeric"
        aria-label={`Собрано: ${item.resource}`}
        value={text ?? item.gathered}
        onChange={e => setText(e.target.value)}
        onFocus={e => e.target.select()}
        onBlur={commitText}
        onKeyDown={e => e.key === 'Enter' && (e.target as HTMLInputElement).blur()}
      />
      <button type="button" className="step" aria-label="Плюс один" onClick={() => add(1)}>+</button>
      {full ? (
        <>
          <span className="of">/ {item.needed}</span>
          {!item.done && <button type="button" className="btn ghost sm" onClick={() => add(STACK)}>+1 стак</button>}
          {!item.done && item.gathered < item.needed && (
            <button type="button" className="btn ghost sm" onClick={() => changeGathered(item.id, (_, i) => i.needed)}>Всё собрал</button>
          )}
        </>
      ) : (
        <button type="button" className="step wide" title="Плюс стак (64)" aria-label="Плюс стак" onClick={() => add(STACK)}>+ст</button>
      )}
    </div>
  );
}
