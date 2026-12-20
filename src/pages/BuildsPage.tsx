import { useState, type FormEvent } from 'react';
import { Link, useParams } from 'react-router';
import { addBuild, perform } from '../api/actions';
import { useData } from '../api/useData';
import { BuildCard } from '../components/BuildCard';
import { Empty } from '../components/ui';
import { byCreated } from '../lib/game';

function NewBuildForm() {
  const [name, setName] = useState('');
  const [desc, setDesc] = useState('');
  const submit = (e: FormEvent) => {
    e.preventDefault();
    if (!name.trim()) return;
    void perform(addBuild(name, desc), `Постройка «${name.trim()}» создана`);
    setName('');
    setDesc('');
  };
  return (
    <form className="card" onSubmit={submit}>
      <h2>Новая постройка</h2>
      <div className="row">
        <input placeholder="Название, напр. Ферма железа" aria-label="Название постройки" required maxLength={80} value={name} onChange={e => setName(e.target.value)} />
        <input placeholder="Описание (необязательно)" aria-label="Описание" maxLength={160} value={desc} onChange={e => setDesc(e.target.value)} />
        <button className="btn go">Создать</button>
      </div>
    </form>
  );
}

export function BuildsPage() {
  const { data } = useData();
  if (!data) return null;
  const builds = [...data.builds].sort(byCreated);
  return (
    <>
      {data.isAdmin && <NewBuildForm />}
      {builds.length ? (
        <div className="builds">{builds.map(b => <BuildCard key={b.id} build={b} />)}</div>
      ) : (
        <Empty title="Построек пока нет">{data.isAdmin ? 'Создайте первую постройку выше.' : 'Админ ещё не добавил постройки.'}</Empty>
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
      {b ? <BuildCard build={b} linked={false} /> : <Empty title="Постройка не найдена">Возможно, её удалили.</Empty>}
    </>
  );
}
