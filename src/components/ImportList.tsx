import { useState } from 'react';
import type { Amount } from '../api/types';
import { useData } from '../api/useData';
import { clampInt, stacks } from '../lib/game';
import { importPrompt, parseList } from '../lib/importList';
import { knownNames, nameKey } from '../lib/resources';
import { toast } from '../lib/toast';
import { ItemIcon } from './ItemIcon';

type Mode = 'add' | 'replace';
interface Row { key: number; name: string; qty: string; unsure: boolean }

/** Copy the prompt, paste the neural network's answer, check the rows, send them all at once. */
export function ImportList({ have, submitLabel, blocked = '', onBuildName, onSubmit, onClose }: {
  /** amounts already in the build, by nameKey */
  have: Map<string, number>;
  submitLabel: string;
  /** why it cannot be sent yet */
  blocked?: string;
  onBuildName?: (name: string) => void;
  onSubmit: (list: Amount[], mode: Mode) => Promise<unknown>;
  onClose: () => void;
}) {
  const { data: d } = useData();
  const [text, setText] = useState('');
  const [error, setError] = useState('');
  const [rows, setRows] = useState<Row[] | null>(null);
  const [mode, setMode] = useState<Mode>('add');
  const [busy, setBusy] = useState(false);
  if (!d) return null;
  const prompt = importPrompt(d.recipes);

  const copy = async () => {
    try {
      await navigator.clipboard.writeText(prompt);
      toast.ok('Промпт скопирован');
    } catch {
      toast.error('Не получилось скопировать. Откройте «Показать промпт» и скопируйте вручную.');
    }
  };
  const read = (v: string) => {
    setText(v);
    setError('');
    if (!v.trim()) return;
    const r = parseList(v);
    if ('error' in r) return setError(r.error);
    setRows(r.rows.map((x, key) => ({ key, name: x.name, qty: x.qty ? String(x.qty) : '', unsure: x.unsure })));
    if (r.build) onBuildName?.(r.build);
  };
  const set = (key: number, p: Partial<Row>) => setRows(rs => rs && rs.map(r => (r.key === key ? { ...r, ...p, unsure: false } : r)));

  if (!rows) {
    return (
      <section className="import">
        <h3>Список от нейросети</h3>
        <ol>
          <li>
            Отправьте нейросети этот промпт и скриншот ресурсов.
            <div className="import-copy"><button type="button" className="btn go sm" onClick={() => void copy()}>Скопировать промпт</button></div>
            <details>
              <summary>Показать промпт</summary>
              <textarea readOnly rows={8} aria-label="Промпт" value={prompt} onFocus={e => e.target.select()} />
            </details>
          </li>
          <li>
            Вставьте сюда её ответ.
            <textarea rows={5} aria-label="Ответ нейросети" placeholder='{"build":"…","items":[{"name":"Воронка","qty":5}]}' value={text} onChange={e => read(e.target.value)} />
            {error && <p className="import-err" role="alert">{error}</p>}
          </li>
        </ol>
        <button type="button" className="btn ghost sm" onClick={onClose}>Отмена</button>
      </section>
    );
  }

  const recipes = new Set(d.recipes.map(r => nameKey(r.name)));
  const bad = rows.some(r => !r.name.trim() || !clampInt(r.qty));
  const repeats = rows.some(r => have.has(nameKey(r.name)));
  const unsure = rows.filter(r => r.unsure).length;
  const submit = async () => {
    setBusy(true);
    const r = await onSubmit(rows.map(x => ({ name: x.name.trim(), qty: clampInt(x.qty) })), mode);
    setBusy(false);
    if (r) onClose();
  };
  return (
    <section className="import">
      <h3>Проверьте список</h3>
      {unsure > 0 && <p className="import-err">Сверьте со скриншотом выделенные строки: {unsure}. Нейросеть в них не уверена.</p>}
      {repeats && (
        <label className="import-mode">
          Часть вещей уже есть в постройке:{' '}
          <select value={mode} onChange={e => setMode(e.target.value as Mode)}>
            <option value="add">прибавить</option>
            <option value="replace">заменить количество</option>
          </select>
        </label>
      )}
      <datalist id="import-names">{knownNames(d.recipes).map(n => <option key={n} value={n} />)}</datalist>
      <ul className="import-rows">
        {rows.map(r => {
          const qty = clampInt(r.qty), old = have.get(nameKey(r.name));
          return (
            <li key={r.key} className={r.unsure || !qty ? 'unsure' : ''}>
              <ItemIcon name={r.name} size="sm" />
              <input list="import-names" aria-label="Название" maxLength={60} value={r.name} onChange={e => set(r.key, { name: e.target.value })} />
              <input type="number" min={1} aria-label={`Количество: ${r.name}`} value={r.qty} onChange={e => set(r.key, { qty: e.target.value })} />
              <button type="button" className="ic sm" aria-label={`Убрать: ${r.name}`} onClick={() => setRows(rows.filter(x => x !== r))}>✕</button>
              <span className="muted small">
                {[
                  qty >= 64 && stacks(qty),
                  recipes.has(nameKey(r.name)) && 'разложится до сырья',
                  old !== undefined && qty > 0 && `было ${old}, станет ${mode === 'add' ? old + qty : qty}`,
                ].filter(Boolean).join(' · ')}
              </span>
            </li>
          );
        })}
      </ul>
      {(blocked || bad) && <p className="import-err">{blocked || 'Впишите название и количество в каждой строке.'}</p>}
      <div className="bact">
        <button type="button" className="btn go" disabled={busy || bad || !!blocked || !rows.length} onClick={() => void submit()}>{submitLabel} ({rows.length})</button>
        <button type="button" className="btn ghost" onClick={() => { setRows(null); setText(''); }}>Вставить другой</button>
        <button type="button" className="btn ghost" onClick={onClose}>Отмена</button>
      </div>
    </section>
  );
}
