import { Link, NavLink, Outlet } from 'react-router';
import { logout, perform } from '../api/actions';
import { useLiveStatus, useLiveUpdates } from '../api/store';
import { useData } from '../api/useData';
import { Avatar, Skeleton, Toaster } from './ui';

const LIVE_TEXT = { online: 'В сети: изменения приходят сразу', connecting: 'Подключаюсь…', offline: 'Нет связи с сервером' } as const;

function MeBox() {
  const { data } = useData();
  const live = useLiveStatus();
  const dot = <span className={`live ${live}`} title={LIVE_TEXT[live]} aria-label={LIVE_TEXT[live]} />;
  if (!data) return <div className="me">{dot}Подключаюсь…</div>;
  const me = data.me;
  return (
    <div className="me">
      {dot}
      {me ? (
        <>
          <Avatar name={me.name} />
          <span>Вы: <b>{me.name}</b></span>
          {me.admin && <span className="badge">Админ</span>}
          <button type="button" className="btn sm light" onClick={() => void perform(logout(), 'Вы вышли')}>Выйти</button>
        </>
      ) : (
        <>
          <span>Гость — только просмотр</span>
          <Link to="/my" className="btn sm light">Войти</Link>
        </>
      )}
    </div>
  );
}

export function Layout() {
  useLiveUpdates();
  const { query, data } = useData();
  return (
    <>
      <header className="top">
        <div className="wrap toprow">
          <div>
            <h1><Link to="/my">Чек-лист построек</Link></h1>
            <p className="sub">Кто что добывает для общих построек на сервере</p>
          </div>
          <MeBox />
        </div>
        <nav className="wrap tabs" aria-label="Разделы">
          <NavLink to="/my">Мои задания</NavLink>
          <NavLink to="/builds">Постройки</NavLink>
          <NavLink to="/colonies">Колонии</NavLink>
          <NavLink to="/crafts">Крафты</NavLink>
          <NavLink to="/players">Игроки</NavLink>
        </nav>
      </header>
      <div className="dirt" aria-hidden="true" />
      <main className="wrap">
        {data ? (
          <Outlet />
        ) : query.isError ? (
          <div className="card empty">
            <h2>Сервер не отвечает</h2>
            <p>{query.error.message} Бесплатный сервер мог уснуть — он просыпается до минуты.</p>
            <button type="button" className="btn go" onClick={() => void query.refetch()}>Попробовать снова</button>
          </div>
        ) : (
          <Skeleton />
        )}
        <p className="note">Постройки колонии видят только её игроки, приглашённые помощники и админ, общие — все, кто вошёл. Оформляет их админ или владелец колонии, а прогресс каждый отмечает сам.</p>
      </main>
      <Toaster />
    </>
  );
}
