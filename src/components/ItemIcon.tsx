import { useEffect, useRef, useState } from 'react';
import { perform, saveIcon } from '../api/actions';
import { useData } from '../api/useData';
import { toIcon } from '../lib/image';
import { nameKey } from '../lib/resources';
import { toast } from '../lib/toast';
import { BlockIcon, ConfirmButton, type IconSize } from './ui';

/** Pick a file or press Ctrl+V; the picture is saved for this thing everywhere at once. */
function PictureDialog({ name, onClose }: { name: string; onClose: () => void }) {
  const { data: d } = useData();
  const ref = useRef<HTMLDialogElement>(null);
  const fileRef = useRef<HTMLInputElement>(null);
  const [busy, setBusy] = useState(false);
  const has = !!d?.icons[nameKey(name)];

  const save = async (file: Blob | undefined) => {
    if (!file || busy) return;
    setBusy(true);
    const r = await perform(toIcon(file).then(png => saveIcon(name, png)), `Картинка для «${name}» сохранена`);
    setBusy(false);
    if (r) onClose();
  };
  const latest = useRef(save);
  latest.current = save;
  useEffect(() => {
    ref.current?.showModal();
    const paste = (e: ClipboardEvent) => {
      e.preventDefault();
      const file = [...(e.clipboardData?.files ?? [])].find(f => f.type.startsWith('image/'));
      if (file) void latest.current(file);
      else toast.error('В буфере нет картинки. Скопируйте саму картинку, а не ссылку на неё.');
    };
    document.addEventListener('paste', paste);
    return () => document.removeEventListener('paste', paste);
  }, []);

  return (
    <dialog ref={ref} className="card pic-dialog" aria-label={`Картинка: ${name}`} onClose={onClose} onClick={e => { e.stopPropagation(); if (e.target === ref.current) onClose(); }}>
      <div className="pic-body">
        <div className="pic-head"><BlockIcon name={name} size="lg" /><h2>{name}</h2></div>
        <p>Выберите файл или скопируйте картинку и нажмите <kbd>Ctrl</kbd>+<kbd>V</kbd>. Она появится у этого предмета во всех постройках.</p>
        <input ref={fileRef} type="file" accept="image/*" hidden onChange={e => { void save(e.target.files?.[0]); e.target.value = ''; }} />
        <div className="bact">
          <button type="button" className="btn go" disabled={busy} onClick={() => fileRef.current?.click()}>{busy ? 'Сохраняю…' : 'Выбрать файл'}</button>
          {has && <ConfirmButton disabled={busy} confirmText="Точно убрать?" onConfirm={() => void perform(saveIcon(name, ''), 'Картинка убрана')}>Убрать картинку</ConfirmButton>}
          <button type="button" className="btn ghost" onClick={onClose}>Закрыть</button>
        </div>
      </div>
    </dialog>
  );
}

/** A thing's icon; the admin clicks it to set the picture. */
export function ItemIcon({ name, size }: { name: string; size?: IconSize }) {
  const { data: d } = useData();
  const [open, setOpen] = useState(false);
  if (!d?.isAdmin || !name.trim()) return <BlockIcon name={name} size={size} />;
  const has = !!d.icons[nameKey(name)];
  return (
    <>
      <button type="button" className={`pic-btn${has ? '' : ' none'}`} title={has ? 'Сменить картинку' : 'Добавить картинку'} aria-label={`Картинка: ${name}`} onClick={() => setOpen(true)}>
        <BlockIcon name={name} size={size} />
      </button>
      {open && <PictureDialog name={name.trim()} onClose={() => setOpen(false)} />}
    </>
  );
}

/** For forms: a picture for the thing whose name is being typed. */
export function PictureButton({ name }: { name: string }) {
  const [open, setOpen] = useState(false);
  const empty = !name.trim();
  return (
    <>
      <button type="button" className="btn ghost sm pic-form" disabled={empty} title={empty ? 'Сначала впишите название' : undefined} onClick={() => setOpen(true)}>
        {!empty && <BlockIcon name={name} size="sm" />} Картинка
      </button>
      {open && <PictureDialog name={name.trim()} onClose={() => setOpen(false)} />}
    </>
  );
}
