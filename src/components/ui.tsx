import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useRef,
  useState,
  type ButtonHTMLAttributes,
  type ReactNode,
} from 'react';

export function cx(...parts: Array<string | false | null | undefined>): string {
  return parts.filter(Boolean).join(' ');
}

export function Button({
  variant = 'primary',
  size,
  loading,
  className,
  children,
  disabled,
  ...rest
}: ButtonHTMLAttributes<HTMLButtonElement> & {
  variant?: 'primary' | 'ghost' | 'accent' | 'danger';
  size?: 'small';
  loading?: boolean;
}) {
  return (
    <button
      {...rest}
      className={cx('btn', variant !== 'primary' && variant, size, className)}
      disabled={disabled || loading}
    >
      {loading ? <span className={cx('spinner', variant === 'ghost' && 'dark')} /> : null}
      {children}
    </button>
  );
}

export function Badge({
  children,
  tone,
}: {
  children: ReactNode;
  tone?: 'ok' | 'warn' | 'danger' | 'blue' | 'plain';
}) {
  return <span className={cx('badge', tone)}>{children}</span>;
}

export function Card({
  title,
  action,
  children,
  className,
  tight,
}: {
  title?: ReactNode;
  action?: ReactNode;
  children: ReactNode;
  className?: string;
  tight?: boolean;
}) {
  return (
    <section className={cx('card', tight && 'tight', className)}>
      {(title || action) && (
        <div className="card-head">
          {typeof title === 'string' ? <h2 style={{ fontSize: 17 }}>{title}</h2> : title}
          {action}
        </div>
      )}
      {children}
    </section>
  );
}

export function Field({
  label,
  hint,
  children,
  style,
}: {
  label: string;
  hint?: string;
  children: ReactNode;
  style?: React.CSSProperties;
}) {
  return (
    <div className="field" style={style}>
      <label>{label}</label>
      {children}
      {hint ? <span className="hint">{hint}</span> : null}
    </div>
  );
}

export function ModelPicker({
  value,
  options,
  onChange,
  placeholder,
  disabled,
  allowCustom,
  emptyHint,
}: {
  value?: string;
  options: string[];
  onChange: (value: string) => void;
  placeholder?: string;
  disabled?: boolean;
  allowCustom?: boolean;
  emptyHint?: string;
}) {
  const [open, setOpen] = useState(false);
  const [query, setQuery] = useState('');
  const rootRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (!open) return;
    const onDown = (e: MouseEvent) => {
      if (rootRef.current && !rootRef.current.contains(e.target as Node)) setOpen(false);
    };
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') setOpen(false);
    };
    document.addEventListener('mousedown', onDown);
    document.addEventListener('keydown', onKey);
    return () => {
      document.removeEventListener('mousedown', onDown);
      document.removeEventListener('keydown', onKey);
    };
  }, [open]);

  const q = query.trim().toLowerCase();
  const filtered = Array.from(new Set(options)).filter((m) => !q || m.toLowerCase().includes(q));
  const custom = allowCustom ? query.trim() : '';
  const showCustom = Boolean(custom && !options.includes(custom));

  function choose(model: string) {
    onChange(model);
    setOpen(false);
    setQuery('');
  }

  return (
    <div className="picker" ref={rootRef}>
      <button
        type="button"
        className="picker-trigger"
        disabled={disabled}
        aria-haspopup="listbox"
        aria-expanded={open}
        onClick={() => {
          if (disabled) return;
          setOpen((o) => !o);
          setQuery('');
        }}
      >
        <span className={cx('picker-value', !value && 'placeholder')}>{value || placeholder || 'Choose a model'}</span>
        <svg width="12" height="12" viewBox="0 0 12 12" aria-hidden="true">
          <path d="M2.5 4.5L6 8l3.5-3.5" fill="none" stroke="currentColor" strokeWidth="1.5" strokeLinecap="round" strokeLinejoin="round" />
        </svg>
      </button>
      {open ? (
        <div className="picker-panel">
          <input
            className="picker-search"
            autoFocus
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === 'Enter') {
                e.preventDefault();
                const exact = filtered.find((m) => m.toLowerCase() === q);
                if (exact) choose(exact);
                else if (filtered.length) choose(filtered[0]);
                else if (showCustom) choose(custom);
              }
            }}
            placeholder="Search models…"
            aria-label="Search models"
          />
          <div className="picker-list" role="listbox">
            {filtered.map((m) => (
              <button
                type="button"
                key={m}
                role="option"
                aria-selected={m === value}
                className={cx('picker-option', m === value && 'selected')}
                onClick={() => choose(m)}
              >
                <span>{m}</span>
                {m === value ? <Icon name="check" size={13} /> : null}
              </button>
            ))}
            {showCustom ? (
              <button type="button" className="picker-option custom" onClick={() => choose(custom)}>
                <span>
                  Use custom model: <b>{custom}</b>
                </span>
              </button>
            ) : null}
            {!filtered.length && !showCustom ? (
              <div className="picker-empty">{emptyHint || 'No models yet. Fetch the model list from the provider first.'}</div>
            ) : null}
          </div>
        </div>
      ) : null}
    </div>
  );
}

export function Modal({
  title,
  onClose,
  children,
  footer,
}: {
  title: string;
  onClose: () => void;
  children: ReactNode;
  footer?: ReactNode;
}) {
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose();
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [onClose]);

  return (
    <div className="modal-back" onMouseDown={(e) => e.target === e.currentTarget && onClose()}>
      <div className="modal" role="dialog" aria-label={title}>
        <div className="card-head">
          <h2>{title}</h2>
          <button className="icon-btn" onClick={onClose} aria-label="Close">
            <Icon name="close" />
          </button>
        </div>
        {children}
        {footer ? <div className="row" style={{ justifyContent: 'flex-end', marginTop: 16 }}>{footer}</div> : null}
      </div>
    </div>
  );
}

export function EmptyState({ title, children }: { title: string; children?: ReactNode }) {
  return (
    <div className="empty">
      <div style={{ fontWeight: 600, color: 'var(--ink-2)', marginBottom: 4 }}>{title}</div>
      {children}
    </div>
  );
}

export function Spinner({ dark }: { dark?: boolean }) {
  return <span className={cx('spinner', dark && 'dark')} />;
}

export function Progress({ value }: { value: number }) {
  return (
    <div className="progress">
      <span style={{ width: `${Math.max(0, Math.min(100, value))}%` }} />
    </div>
  );
}

/* ---------------- toast ---------------- */

const ToastContext = createContext<{ push: (message: string) => void }>({ push: () => undefined });

export function ToastProvider({ children }: { children: ReactNode }) {
  const [message, setMessage] = useState<string | null>(null);
  const push = useCallback((m: string) => {
    setMessage(m);
    window.setTimeout(() => setMessage((cur) => (cur === m ? null : cur)), 4200);
  }, []);
  return (
    <ToastContext.Provider value={{ push }}>
      {children}
      {message ? <div className="toast">{message}</div> : null}
    </ToastContext.Provider>
  );
}

export function useToast() {
  return useContext(ToastContext);
}

/* ---------------- icons ---------------- */

const PATHS: Record<string, ReactNode> = {
  plus: <path d="M8 3.5v9M3.5 8h9" />,
  doc: (
    <>
      <path d="M4 2.2h5l3.2 3.2v8.4H4z" />
      <path d="M9 2.4v3.2h3.1M5.8 8h4.6M5.8 10.4h4.6" />
    </>
  ),
  chat: <path d="M2.6 4.2h10.8v6.6h-6l-3 2.4v-2.4H2.6z" />,
  clock: (
    <>
      <circle cx="8" cy="8" r="5.5" />
      <path d="M8 5v3.2l2.1 1.3" />
    </>
  ),
  menu: <path d="M2.5 4.5h11M2.5 8h11M2.5 11.5h11" />,
  close: <path d="M4 4l8 8M12 4l-8 8" />,
  search: (
    <>
      <circle cx="7" cy="7" r="4.2" />
      <path d="M10.2 10.2L13.5 13.5" />
    </>
  ),
  settings: (
    <>
      <circle cx="8" cy="8" r="2.2" />
      <path d="M8 1.8v1.6M8 12.6v1.6M1.8 8h1.6M12.6 8h1.6M3.6 3.6l1.1 1.1M11.3 11.3l1.1 1.1M12.4 3.6l-1.1 1.1M4.7 11.3l-1.1 1.1" />
    </>
  ),
  trash: <path d="M3.5 4.5h9M6.5 4.5V3h3v1.5M5 4.5l.6 8.5h4.8l.6-8.5" />,
  check: <path d="M3.5 8.5l3 3 6-7" />,
  download: <path d="M8 2.5v7M5 7l3 3 3-3M3.5 13h9" />,
  folder: <path d="M2.4 4.4h4l1.2 1.6h6v7.4H2.4z" />,
  shield: <path d="M8 2l5 2v4.2c0 3-2.2 4.9-5 5.8-2.8-.9-5-2.8-5-5.8V4z" />,
  spark: <path d="M8 2l1.5 4L13.5 7.5l-4 1.5L8 13l-1.5-4L2.5 7.5l4-1.5z" />,
  arrow: <path d="M3 8h9.5M9 4.5L12.5 8 9 11.5" />,
  book: <path d="M3 3.2h4.2c.8 0 1.3.5 1.3 1.3v8.3c0-.8-.5-1.3-1.3-1.3H3zM13 3.2H8.8c-.8 0-1.3.5-1.3 1.3v8.3c0-.8.5-1.3 1.3-1.3H13z" />,
  calendar: (
    <>
      <rect x="2.5" y="3.5" width="11" height="10" rx="1.4" />
      <path d="M2.5 6.5h11M5.5 2v2.5M10.5 2v2.5" />
    </>
  ),
};

export function Icon({ name, size = 16 }: { name: keyof typeof PATHS | string; size?: number }) {
  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 16 16"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.5"
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
      style={{ flex: '0 0 auto' }}
    >
      {PATHS[name] ?? PATHS.doc}
    </svg>
  );
}
