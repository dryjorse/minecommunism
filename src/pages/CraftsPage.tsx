import { useState } from 'react';
import { deleteRecipe, saveRecipe, withRecipeUndo } from '../api/actions';
import type { Recipe } from '../api/types';
import { useData } from '../api/useData';
import { RecipeForm } from '../components/RecipeForm';
import { ItemIcon } from '../components/ItemIcon';
import { ConfirmButton, Empty } from '../components/ui';
import { byName } from '../lib/game';
import { nameKey } from '../lib/resources';

const save = (r: Omit<Recipe, 'id'>, id?: string) => withRecipeUndo(saveRecipe(r, id), `Рецепт «${r.name}» сохранён`);

export function CraftsPage() {
  const { data: d } = useData();
  const [q, setQ] = useState('');
  const [editing, setEditing] = useState('');
  if (!d) return null;
  const list = d.recipes.filter(r => !nameKey(q) || [r, ...r.from].some(x => nameKey(x.name).includes(nameKey(q)))).sort(byName);
  return (
    <>
      {d.isAdmin && (
        <section className="card">
          <h2>Новый рецепт</h2>
          <RecipeForm onSave={save} />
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
                {editing === r.id ? <RecipeForm recipe={r} onSave={x => save(x, r.id)} onClose={() => setEditing('')} /> : (
                  <>
                    <ItemIcon name={r.name} size="sm" />
                    <span className="recipe-text"><b>{r.name}</b> × {r.out} <span className="muted">← {r.from.map(f => `${f.name} ${f.qty}`).join(' + ')}</span>{r.game && <> <span className="badge" title="Мод взял этот рецепт из игры">из игры</span></>}</span>
                    {d.isAdmin && (
                      <span className="recipe-tools">
                        <button type="button" className="btn ghost sm" onClick={() => setEditing(r.id)}>Изменить</button>
                        <ConfirmButton className="ic sm" title={`Удалить рецепт: ${r.name}`} confirmText="Удалить?" onConfirm={() => void withRecipeUndo(deleteRecipe(r.id), `Рецепт «${r.name}» удалён`)}>✕</ConfirmButton>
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
