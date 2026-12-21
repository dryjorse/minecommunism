import { useState, type FormEvent } from 'react';
import { deleteRecipe, perform, saveRecipe } from '../api/actions';
import type { Recipe } from '../api/types';
import { useData } from '../api/useData';
import { BlockIcon, ConfirmButton, Empty } from '../components/ui';
import { byName, clampInt } from '../lib/game';
import { RESOURCE_NAMES } from '../lib/resources';

function RecipeForm({ recipe, onClose }: { recipe?: Recipe; onClose?: () => void }) {
  const blank = [{ name: '', qty: '1' }];
  const [name, setName] = useState(recipe?.name ?? '');
  const [out, setOut] = useState(String(recipe?.out ?? 1));
  const [from, setFrom] = useState(recipe ? recipe.from.map(f => ({ name: f.name, qty: String(f.qty) })) : blank);
  const [busy, setBusy] = useState(false);
  const set = (k: number, p: Partial<{ name: string; qty: string }>) => setFrom(fs => fs.map((f, j) => (j === k ? { ...f, ...p } : f)));
  const submit = async (e: FormEvent) => {
    e.preventDefault();
    setBusy(true);
    const r = await perform(
      saveRecipe({ name: name.trim(), out: clampInt(out), from: from.map(f => ({ name: f.name.trim(), qty: clampInt(f.qty) })) }, recipe?.id),
      `Рецепт «${name.trim()}» сохранён`,
    );
    setBusy(false);
    if (!r) return;
    if (onClose) onClose();
    else { setName(''); setOut('1'); setFrom(blank); }
  };
  return (
    <form className="recipe-form" onSubmit={submit}>
      <div className="recipe-line">
        <input list="craft-names" placeholder="Что получается, напр. Верстак" aria-label="Что получается" required maxLength={60} value={name} onChange={e => setName(e.target.value)} />
        <input type="number" min={1} max={6400} required aria-label="Сколько выходит за один крафт" title="Сколько выходит за один крафт" value={out} onChange={e => setOut(e.target.value)} />
        <span className="muted">шт. из:</span>
      </div>
      {from.map((f, k) => (
        <div key={k} className="recipe-line">
          <input list="craft-names" placeholder="Ингредиент, напр. Дубовые доски" aria-label={`Ингредиент ${k + 1}`} required maxLength={60} value={f.name} onChange={e => set(k, { name: e.target.value })} />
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

export function CraftsPage() {
  const { data: d } = useData();
  const [q, setQ] = useState('');
  const [editing, setEditing] = useState('');
  if (!d) return null;
  const norm = (s: string) => s.trim().toLowerCase().replace(/ё/g, 'е');
  const list = d.recipes.filter(r => !norm(q) || [r, ...r.from].some(x => norm(x.name).includes(norm(q)))).sort(byName);
  const names = [...new Set([...RESOURCE_NAMES, ...d.recipes.flatMap(r => [r.name, ...r.from.map(f => f.name)])])].sort();
  return (
    <>
      <datalist id="craft-names">{names.map(n => <option key={n} value={n} />)}</datalist>
      {d.isAdmin && (
        <section className="card">
          <h2>Новый рецепт</h2>
          <RecipeForm />
        </section>
      )}
      <section className="card">
        <h2>Крафты</h2>
        <p className="muted">По этим рецептам постройки раскладываются до сырья. Вещь без рецепта считается сырьём: её нужно добыть.</p>
        <input type="search" className="recipe-search" placeholder="Поиск по вещи или ингредиенту" aria-label="Поиск рецепта" value={q} onChange={e => setQ(e.target.value)} />
        {list.length ? (
          <ul className="recipes">
            {list.map(r => (
              <li key={r.id}>
                {editing === r.id ? <RecipeForm recipe={r} onClose={() => setEditing('')} /> : (
                  <>
                    <BlockIcon name={r.name} small />
                    <span className="recipe-text"><b>{r.name}</b> × {r.out} <span className="muted">← {r.from.map(f => `${f.name} ${f.qty}`).join(' + ')}</span></span>
                    {d.isAdmin && (
                      <span className="recipe-tools">
                        <button type="button" className="btn ghost sm" onClick={() => setEditing(r.id)}>Изменить</button>
                        <ConfirmButton className="ic sm" title={`Удалить рецепт: ${r.name}`} confirmText="Удалить?" onConfirm={() => void perform(deleteRecipe(r.id), `Рецепт «${r.name}» удалён`)}>✕</ConfirmButton>
                      </span>
                    )}
                  </>
                )}
              </li>
            ))}
          </ul>
        ) : <Empty title="Ничего не найдено">Попробуйте другое слово.</Empty>}
      </section>
    </>
  );
}
