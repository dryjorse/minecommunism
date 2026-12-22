import { useState, type FormEvent } from 'react';
import { Link, useParams } from 'react-router';
import { addBuild, addBuildFromList, perform } from '../api/actions';
import { useData } from '../api/useData';
import { BuildCard } from '../components/BuildCard';
import { ImportList } from '../components/ImportList';
import { Empty } from '../components/ui';
import { byCreated } from '../lib/game';

function NewBuildForm() {
  const { data: d } = useData();
  const [picked, setPicked] = useState('');
  const [name, setName] = useState('');
  const [desc, setDesc] = useState('');
  const [importing, setImporting] = useState(false);
  const colonyId = d?.isAdmin ? picked : d?.myColony?.id ?? '';
  const submit = (e: FormEvent) => {
    e.preventDefault();
    if (!name.trim()) return;
    if (importing) return;
    void perform(addBuild(name, desc, colonyId), `Постройка «${name.trim()}» создана`);
    setName('');
    setDesc('');
  };
  return (
    <section className="card">
    <form onSubmit={submit}>
      <h2>Новая постройка{!d?.isAdmin && d?.myColony && ` колонии «${d.myColony.name}»`}</h2>
      <div className="row">
        <input placeholder="Название, напр. Ферма железа" aria-label="Название постройки" required maxLength={80} value={name} onChange={e => setName(e.target.value)} />
        <input placeholder="Описание (необязательно)" aria-label="Описание" maxLength={160} value={desc} onChange={e => setDesc(e.target.value)} />
        {d?.isAdmin && d.colonies.length > 0 && (
          <select aria-label="Кто увидит постройку" value={picked} onChange={e => setPicked(e.target.value)}>
            <option value="">Общая, видят все</option>
            {d.colonies.map(c => <option key={c.id} value={c.id}>Только {c.name}</option>)}
          </select>
        )}
        {!importing && <button className="btn go">Создать</button>}
        {!importing && <button type="button" className="btn" onClick={() => setImporting(true)}>Создать из списка</button>}
      </div>
    </form>
    {importing && (
      <ImportList
        have={new Map()}
        submitLabel="Создать постройку"
        blocked={name.trim() ? '' : 'Впишите название постройки выше.'}
        onBuildName={n => setName(old => old.trim() ? old : n)}
        onSubmit={async list => {
          const r = await perform(addBuildFromList(name.trim(), desc, colonyId, list), `Постройка «${name.trim()}» создана`);
          if (r) { setName(''); setDesc(''); }
          return r;
        }}
        onClose={() => setImporting(false)}
      />
    )}
    </section>
  );
}

export function BuildsPage() {
  const { data } = useData();
  if (!data) return null;
  if (!data.me) return <Empty title="Постройки видны после входа"><Link to="/my">Войдите</Link>, чтобы увидеть общие постройки и постройки своей колонии.</Empty>;
  const canCreate = data.isAdmin || !!data.myColony;
  const builds = [...data.builds].sort(byCreated);
  const active = builds.filter(b => !b.off), off = builds.filter(b => b.off);
  return (
    <>
      {canCreate && <NewBuildForm />}
      {active.length > 0 && <div className="builds">{active.map(b => <BuildCard key={b.id} build={b} />)}</div>}
      {!builds.length && (
        <Empty title="Построек пока нет">{canCreate ? 'Создайте первую постройку выше.' : 'Их добавит админ или владелец вашей колонии.'}</Empty>
      )}
      {builds.length > 0 && !active.length && <Empty title="Активных построек нет">Неактивные лежат ниже.</Empty>}
      {off.length > 0 && (
        <details className="card off-builds">
          <summary>Неактивные ({off.length})</summary>
          <div className="builds">{off.map(b => <BuildCard key={b.id} build={b} />)}</div>
        </details>
      )}
    </>
  );
}

export function BuildPage() {
  const { id } = useParams();
  const { data } = useData();
  if (!data) return null;
  const b = data.builds.find(x => x.id === id);
  return (
    <>
      <p className="crumbs"><Link to="/builds">← Все постройки</Link></p>
      {b ? <BuildCard build={b} linked={false} /> : <Empty title="Постройка не найдена">Возможно, её удалили, или она другой колонии.</Empty>}
    </>
  );
}
