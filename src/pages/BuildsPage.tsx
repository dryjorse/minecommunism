import { useState, type FormEvent } from 'react';
import { Link, useParams } from 'react-router';
import { addBuild, perform } from '../api/actions';
import { useData } from '../api/useData';
import { BuildCard } from '../components/BuildCard';
import { Empty } from '../components/ui';
import { byCreated } from '../lib/game';

function NewBuildForm() {
  const { data: d } = useData();
  const [picked, setPicked] = useState('');
  const [name, setName] = useState('');
  const [desc, setDesc] = useState('');
  const colonyId = d?.isAdmin ? picked : d?.myColony?.id ?? '';
  const submit = (e: FormEvent) => {
    e.preventDefault();
    if (!name.trim()) return;
    void perform(addBuild(name, desc, colonyId), `Постройка «${name.trim()}» создана`);
    setName('');
    setDesc('');
  };
  return (
    <form className="card" onSubmit={submit}>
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
        <button className="btn go">Создать</button>
      </div>
    </form>
  );
}

export function BuildsPage() {
  const { data } = useData();
  if (!data) return null;
  if (!data.me) return <Empty title="Постройки видны после входа"><Link to="/my">Войдите</Link>, чтобы увидеть общие постройки и постройки своей колонии.</Empty>;
  const canCreate = data.isAdmin || !!data.myColony;
  const builds = [...data.builds].sort(byCreated);
  return (
    <>
      {canCreate && <NewBuildForm />}
      {builds.length ? (
        <div className="builds">{builds.map(b => <BuildCard key={b.id} build={b} />)}</div>
      ) : (
        <Empty title="Построек пока нет">{canCreate ? 'Создайте первую постройку выше.' : 'Их добавит админ или владелец вашей колонии.'}</Empty>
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
