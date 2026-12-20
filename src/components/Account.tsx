import { useState, type FormEvent } from 'react';
import { changePassword, login, perform, register } from '../api/actions';
import { useData } from '../api/useData';

export function AuthPanel() {
  const { data } = useData();
  const [mode, setMode] = useState<'login' | 'register'>('login');
  const [name, setName] = useState('');
  const [password, setPassword] = useState('');
  const [invite, setInvite] = useState('');
  const [busy, setBusy] = useState(false);
  const reg = mode === 'register';
  const needInvite = reg && !!data?.invite;

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    setBusy(true);
    const r = await perform(reg ? register(name.trim(), password, invite.trim()) : login(name.trim(), password), reg ? 'Готово! Вы зарегистрированы' : 'Вы вошли');
    setBusy(false);
    if (r) setPassword('');
  };

  return (
    <form className="card auth" onSubmit={submit}>
      <div className="seg" role="tablist" aria-label="Вход или регистрация">
        {(['login', 'register'] as const).map(m => (
          <button key={m} type="button" role="tab" aria-selected={mode === m} className={mode === m ? 'segb on' : 'segb'} onClick={() => setMode(m)}>
            {m === 'login' ? 'Вход' : 'Регистрация'}
          </button>
        ))}
      </div>
      <h2>{reg ? 'Регистрация игрока' : 'Войдите, чтобы отмечаться'}</h2>
      <p className="muted">
        {reg ? 'Ник из Minecraft — по нему админ раздаёт задания. Пароль придумайте сами, от 6 символов.' : 'Смотреть постройки можно и без входа.'}
      </p>
      <label htmlFor="a-name">Ник в Minecraft</label>
      <input id="a-name" required maxLength={32} autoComplete="username" value={name} onChange={e => setName(e.target.value)} />
      <label htmlFor="a-pass">Пароль</label>
      <input id="a-pass" type="password" required minLength={reg ? 6 : 1} maxLength={200} autoComplete={reg ? 'new-password' : 'current-password'} value={password} onChange={e => setPassword(e.target.value)} />
      {needInvite && (
        <>
          <label htmlFor="a-inv">Код приглашения от админа</label>
          <input id="a-inv" required maxLength={64} autoComplete="off" value={invite} onChange={e => setInvite(e.target.value)} />
        </>
      )}
      <button className="btn go" disabled={busy}>{busy ? 'Секунду…' : reg ? 'Зарегистрироваться' : 'Войти'}</button>
    </form>
  );
}

export function PasswordChange() {
  const [open, setOpen] = useState(false);
  const [oldP, setOldP] = useState('');
  const [newP, setNewP] = useState('');
  const [busy, setBusy] = useState(false);
  const submit = async (e: FormEvent) => {
    e.preventDefault();
    setBusy(true);
    const r = await perform(changePassword(oldP, newP), 'Пароль изменён');
    setBusy(false);
    if (r) { setOldP(''); setNewP(''); setOpen(false); }
  };
  return (
    <details className="card pwbox" open={open} onToggle={e => setOpen((e.target as HTMLDetailsElement).open)}>
      <summary>Сменить пароль</summary>
      <form className="row" onSubmit={submit}>
        <input type="password" placeholder="Старый пароль" aria-label="Старый пароль" required autoComplete="current-password" value={oldP} onChange={e => setOldP(e.target.value)} />
        <input type="password" placeholder="Новый пароль" aria-label="Новый пароль" required minLength={6} autoComplete="new-password" value={newP} onChange={e => setNewP(e.target.value)} />
        <button className="btn go" disabled={busy}>Сохранить</button>
      </form>
    </details>
  );
}
