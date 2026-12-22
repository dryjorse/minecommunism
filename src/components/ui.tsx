import { useEffect, useRef, useState, type CSSProperties, type ReactNode } from 'react';
import { useAppState } from '../api/store';
import { nameKey, playerColor, resourceColor } from '../lib/resources';
import { dismissToast, useToasts } from '../lib/toast';

export type IconSize = 'sm' | 'md' | 'lg';

/** The thing's picture, or a coloured block while it has none. */
export function BlockIcon({ name, size = 'md' }: { name: string; size?: IconSize }) {
  const hash = useAppState().data?.icons[nameKey(name)];
  if (hash) return <img className={`blk pic ${size}`} src={`/api/icons/${hash}`} alt="" />;
  return <span className={`blk ${size}`} style={{ '--c': resourceColor(name) } as CSSProperties} aria-hidden="true" />;
}

export function Avatar({ name, big }: { name: string; big?: boolean }) {
  return (
    <span className={big ? 'head big' : 'head'} style={{ '--c': playerColor(name) } as CSSProperties} aria-hidden="true">
      {(name.trim()[0] ?? '?').toUpperCase()}
    </span>
  );
}

export function ProgressBar({ value, label }: { value: number; label?: string }) {
  const v = Math.round(Math.min(1, Math.max(0, value)) * 100);
  return (
    <div className="bar" role="progressbar" aria-valuemin={0} aria-valuemax={100} aria-valuenow={v} aria-label={label}>
      <i style={{ width: `${v}%` }} />
    </div>
  );
}

export function Tag({ tone, children }: { tone: 'ok' | 'mid' | 'no'; children: ReactNode }) {
  return <span className={`tag ${tone}`}>{children}</span>;
}

/** First click arms it ("Точно удалить?"), the second within 3 s confirms. */
export function ConfirmButton({ onConfirm, children, className = 'btn ghost', confirmText = 'Точно удалить?', title, disabled }: {
  onConfirm: () => void;
  children: ReactNode;
  className?: string;
  confirmText?: string;
  title?: string;
  disabled?: boolean;
}) {
  const [armed, setArmed] = useState(false);
  useEffect(() => {
    if (!armed) return;
    const t = setTimeout(() => setArmed(false), 3000);
    return () => clearTimeout(t);
  }, [armed]);
  return (
    <button
      type="button"
      className={`${className}${armed ? ' armed' : ''}`}
      title={title}
      aria-label={armed ? confirmText : title}
      disabled={disabled}
      onClick={() => (armed ? (setArmed(false), onConfirm()) : setArmed(true))}
    >
      {armed ? confirmText : children}
    </button>
  );
}

/** Text (or number) that the admin edits in place: click, type, Enter saves, Esc cancels. */
export function InlineEdit({ value, onSave, canEdit, type = 'text', maxLength, label, placeholder, className = '', display }: {
  value: string;
  onSave: (v: string) => void;
  canEdit: boolean;
  type?: 'text' | 'number';
  maxLength?: number;
  label: string;
  placeholder?: string;
  className?: string;
  display?: ReactNode;
}) {
  const [editing, setEditing] = useState(false);
  const [draft, setDraft] = useState(value);
  const done = useRef(false);
  if (!canEdit) return display ?? (value ? <span className={className}>{value}</span> : null);
  if (!editing) {
    return (
      <button
        type="button"
        className={`ie ${className}${value ? '' : ' ie-empty'}`}
        title={`Изменить: ${label}`}
        onClick={() => { setDraft(value); done.current = false; setEditing(true); }}
      >
        {value ? display ?? value : placeholder}
      </button>
    );
  }
  const commit = () => {
    if (done.current) return;
    done.current = true;
    setEditing(false);
    const v = draft.trim();
    if (type === 'number' ? Number(v) > 0 && v !== value : v && v !== value) onSave(v);
  };
  return (
    <input
      className={`ie-input ${className}`}
      autoFocus
      aria-label={label}
      type={type}
      min={type === 'number' ? 1 : undefined}
      inputMode={type === 'number' ? 'numeric' : undefined}
      maxLength={maxLength}
      value={draft}
      onChange={e => setDraft(e.target.value)}
      onFocus={e => e.target.select()}
      onBlur={commit}
      onKeyDown={e => {
        if (e.key === 'Enter') commit();
        if (e.key === 'Escape') { done.current = true; setEditing(false); }
      }}
    />
  );
}

export function Toaster() {
  const toasts = useToasts();
  return (
    <div className="toasts" role="status" aria-live="polite">
      {toasts.map(t => (
        <div key={t.id} className={`toast ${t.tone}`}>
          <span className="toast-text" onClick={() => dismissToast(t.id)}>{t.text}</span>
          {t.action && (
            <button type="button" className="btn sm light" onClick={() => { dismissToast(t.id); t.action!.run(); }}>{t.action.label}</button>
          )}
        </div>
      ))}
    </div>
  );
}

export function Empty({ title, children }: { title: string; children?: ReactNode }) {
  return (
    <div className="card empty">
      <h2>{title}</h2>
      {children && <p>{children}</p>}
    </div>
  );
}

export function Skeleton() {
  return (
    <div className="grid" aria-busy="true" aria-label="Загрузка">
      {[0, 1].map(k => (
        <div key={k} className="card sk-card">
          <div className="sk sk-title" />
          <div className="sk sk-bar" />
          {[0, 1, 2, 3].map(r => <div key={r} className="sk sk-row" />)}
        </div>
      ))}
    </div>
  );
}
