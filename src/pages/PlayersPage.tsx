import { useState, type FormEvent } from 'react';
import { deletePlayer, perform, resetDevice, resetPassword } from '../api/actions';
import type { Player } from '../api/types';
import { useData } from '../api/useData';
import { Avatar, ConfirmButton, Empty, ProgressBar } from '../components/ui';
import { byName, leftOf, pct, progressOf, stacks } from '../lib/game';

function ResetPassword({ player }: { player: Player }) {
  const [open, setOpen] = useState(false);
  const [pw, setPw] = useState('');
  if (!open) return <button type="button" className="btn ghost sm" onClick={() => setOpen(true)}>Новый пароль</button>;
  const submit = async (e: FormEvent) => {
    e.preventDefault();
    const r = await perform(resetPassword(player.id, pw), `Пароль для ${player.name} изменён. Передайте его игроку.`);
    if (r) { setPw(''); setOpen(false); }
  };
  return (
    <form className="row inline" onSubmit={submit}>
      <input type="text" autoFocus placeholder="Новый пароль" aria-label={`Новый пароль для ${player.name}`} minLength={6} required autoComplete="off" value={pw} onChange={e => setPw(e.target.value)} />
      <button className="btn go sm">Сохранить</button>
      <button type="button" className="btn ghost sm" onClick={() => setOpen(false)}>Отмена</button>
    </form>
  );
}

export function PlayersPage() {
  const { data } = useData();
  if (!data) return null;
  const players = [...data.players].sort((a, b) => Number(b.admin) - Number(a.admin) || byName(a, b));
  if (!players.length) return <Empty title="Игроков пока нет">Игроки появятся здесь после регистрации.</Empty>;
  return (
    <section className="card">
      <h2>Игроки</h2>
      <p className="muted">Каждый игрок регистрируется сам на вкладке «Мои задания» или в моде для Minecraft.</p>
      <ul className="plist">
        {players.map(pl => {
          const its = data.tasks.filter(i => data.ownerOf(i) === pl.id);
          const p = progressOf(its);
          const colony = data.colonies.find(c => c.members.includes(pl.id));
          const secret = !data.me || (!data.isAdmin && !!colony && !colony.members.includes(data.me.id));
          return (
            <li key={pl.id}>
              <div className="pl-main">
                <Avatar name={pl.name} big />
                <div className="pl-text">
                  <b>{pl.name}</b> {pl.mc && pl.mc !== pl.name && <span className="muted">(в игре {pl.mc})</span>} {pl.admin && <span className="badge">Админ</span>}
                  <small className="muted">
                    {colony && `${colony.name}${colony.owner === pl.id ? ', владелец' : ''} · `}
                    {secret && !its.length ? 'задания скрыты' : its.length ? `заданий ${its.length} · сдано ${its.filter(i => i.done).length} · осталось ${stacks(leftOf(its))}` : 'заданий нет'}
                  </small>
                  {its.length > 0 && <ProgressBar value={p} label={`Прогресс: ${pl.name}`} />}
                </div>
                {its.length > 0 && <b className="pct sm">{pct(p)}</b>}
              </div>
              {data.isAdmin && (!pl.admin || pl.device) && (
                <div className="pl-tools">
                  {pl.device && <ConfirmButton className="btn ghost sm" title="Нужно, если игрок сменил компьютер" confirmText="Точно отвязать?" onConfirm={() => void perform(resetDevice(pl.id), `${pl.name}: мод можно открыть на другом компьютере`)}>Отвязать компьютер</ConfirmButton>}
                  {!pl.admin && <ResetPassword player={pl} />}
                  {!pl.admin && <ConfirmButton className="btn ghost sm" onConfirm={() => void perform(deletePlayer(pl.id), `${pl.name} удалён, его ресурсы стали свободными`)}>Удалить</ConfirmButton>}
                </div>
              )}
            </li>
          );
        })}
      </ul>
    </section>
  );
}

export function NotFoundPage() {
  return <Empty title="Такой страницы нет">Проверьте адрес или выберите раздел сверху.</Empty>;
}
