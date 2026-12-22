import { useId, useState, type FormEvent } from 'react';
import type { Recipe } from '../api/types';
import { useData } from '../api/useData';
import { clampInt } from '../lib/game';
import { knownNames } from '../lib/resources';
import { PictureButton } from './ItemIcon';

/** `fixedName`: the thing is given, only its ingredients are asked. `onSave` resolves to something truthy when saved. */
export function RecipeForm({ recipe, fixedName, onSave, onClose }: {
  recipe?: Recipe;
  fixedName?: string;
  onSave: (r: Omit<Recipe, 'id'>) => Promise<unknown>;
  onClose?: () => void;
}) {
  const { data: d } = useData();
  const listId = useId();
  const blank = [{ name: '', qty: '1' }];
  const [name, setName] = useState(recipe?.name ?? fixedName ?? '');
  const [out, setOut] = useState(String(recipe?.out ?? 1));
  const [from, setFrom] = useState(recipe ? recipe.from.map(f => ({ name: f.name, qty: String(f.qty) })) : blank);
  const [busy, setBusy] = useState(false);
  const set = (k: number, p: Partial<{ name: string; qty: string }>) => setFrom(fs => fs.map((f, j) => (j === k ? { ...f, ...p } : f)));
  const submit = async (e: FormEvent) => {
    e.preventDefault();
    setBusy(true);
    const r = await onSave({ name: name.trim(), out: clampInt(out), from: from.map(f => ({ name: f.name.trim(), qty: clampInt(f.qty) })) });
    setBusy(false);
    if (!r) return;
    if (onClose) onClose();
    else { setName(''); setOut('1'); setFrom(blank); }
  };
  return (
    <form className="recipe-form" onSubmit={submit}>
      <datalist id={listId}>{knownNames(d?.recipes ?? []).map(n => <option key={n} value={n} />)}</datalist>
      <div className="recipe-line">
        <input list={listId} placeholder="Что получается, напр. Верстак" aria-label="Что получается" required maxLength={60} readOnly={!!fixedName} value={name} onChange={e => setName(e.target.value)} />
        <input type="number" min={1} max={6400} required aria-label="Сколько выходит за один крафт" title="Сколько выходит за один крафт" value={out} onChange={e => setOut(e.target.value)} />
        <span className="muted">шт. из:</span>
      </div>
      {d?.isAdmin && <PictureButton name={name} />}
      {from.map((f, k) => (
        <div key={k} className="recipe-line">
          <input list={listId} placeholder="Ингредиент, напр. Дубовые доски" aria-label={`Ингредиент ${k + 1}`} required maxLength={60} value={f.name} onChange={e => set(k, { name: e.target.value })} />
          <input type="number" min={1} max={6400} required aria-label={`Количество ингредиента ${k + 1}`} value={f.qty} onChange={e => set(k, { qty: e.target.value })} />
          <button type="button" className="ic sm" aria-label={`Убрать ингредиент ${k + 1}`} disabled={from.length === 1} onClick={() => setFrom(fs => fs.filter((_, j) => j !== k))}>✕</button>
        </div>
      ))}
      <div className="bact">
        <button type="button" className="btn ghost sm" disabled={from.length >= 9} onClick={() => setFrom(fs => [...fs, { name: '', qty: '1' }])}>+ ингредиент</button>
        <button className="btn go sm" disabled={busy}>Сохранить</button>
        {onClose && <button type="button" className="btn ghost sm" onClick={onClose}>Отмена</button>}
      </div>
    </form>
  );
}
