import { useCallback, useEffect, useState } from 'react';
import type { CaseRecord, DeadlineRecord, DocumentRecord, Provider, Settings, Tab } from './types';
import { DEFAULT_SETTINGS } from './types';
import { Badge, Button, Card, Icon, ToastProvider, cx } from './components/ui';
import { all, get, put, remove } from './lib/db';
import { daysUntil, formatDate, NOT_LEGAL_ADVICE, todayISO } from './lib/legal';
import Dashboard from './pages/Dashboard';
import CasePage from './pages/CasePage';
import SettingsPage from './pages/Settings';

const TABS: Tab[] = ['overview', 'documents', 'assistant', 'memory', 'deadlines', 'timeline', 'issues', 'exhibits', 'draft'];

type Route =
  | { name: 'dashboard' }
  | { name: 'deadlines' }
  | { name: 'settings' }
  | { name: 'case'; id: string; tab: Tab; docId?: string };

function parseHash(): Route {
  const raw = window.location.hash.replace(/^#\/?/, '');
  const parts = raw.split('/').filter(Boolean);
  if (parts[0] === 'settings') return { name: 'settings' };
  if (parts[0] === 'deadlines') return { name: 'deadlines' };
  if (parts[0] === 'case' && parts[1]) {
    const tab = (TABS as string[]).includes(parts[2]) ? (parts[2] as Tab) : 'overview';
    return { name: 'case', id: parts[1], tab, docId: parts[3] };
  }
  return { name: 'dashboard' };
}

export default function App() {
  const [route, setRoute] = useState<Route>(() => parseHash());
  const [settings, setSettings] = useState<Settings>(DEFAULT_SETTINGS);
  const [providers, setProviders] = useState<Provider[]>([]);
  const [cases, setCases] = useState<CaseRecord[]>([]);
  const [deadlines, setDeadlines] = useState<DeadlineRecord[]>([]);
  const [docCount, setDocCount] = useState(0);
  const [navOpen, setNavOpen] = useState(false);

  const refresh = useCallback(async () => {
    const [caseRows, deadlineRows, docs, settingsRow, providerRows] = await Promise.all([
      all<CaseRecord>('cases'),
      all<DeadlineRecord>('deadlines'),
      all<DocumentRecord>('documents'),
      get<Settings>('settings', 'app'),
      all<Provider>('providers'),
    ]);
    setCases([...caseRows].sort((a, b) => b.updatedAt - a.updatedAt));
    setDeadlines([...deadlineRows].sort((a, b) => a.dueDate.localeCompare(b.dueDate)));
    setDocCount(docs.length);
    setProviders(providerRows);
    if (settingsRow) {
      setSettings({ ...DEFAULT_SETTINGS, ...settingsRow });
    } else {
      await put('settings', DEFAULT_SETTINGS);
      setSettings(DEFAULT_SETTINGS);
    }
  }, []);

  useEffect(() => {
    void refresh();
  }, [refresh]);

  useEffect(() => {
    const onHash = () => {
      setRoute(parseHash());
      setNavOpen(false);
    };
    window.addEventListener('hashchange', onHash);
    return () => window.removeEventListener('hashchange', onHash);
  }, []);

  const go = useCallback((path: string) => {
    window.location.hash = path;
    window.scrollTo({ top: 0 });
  }, []);

  const provider = providers.find((p) => p.id === settings.providerId) || providers[0];
  const openDeadlines = deadlines.filter((d) => !d.done);

  return (
    <ToastProvider>
      <div className="shell">
        <aside className={cx('sidebar', navOpen && 'open')}>
          <button className="brand" onClick={() => go('#/')}>
            <span className="brand-mark">
              <Icon name="book" size={18} />
            </span>
            <span>
              <span className="brand-name">Pro Se Desk</span>
              <span className="brand-sub" style={{ display: 'block' }}>
                Case memory
              </span>
            </span>
          </button>

          <nav className="nav">
            <div className="nav-label">Workspace</div>
            <button className={cx('nav-item', route.name === 'dashboard' && 'active')} onClick={() => go('#/')}>
              <Icon name="folder" /> Cases
            </button>
            <button className={cx('nav-item', route.name === 'deadlines' && 'active')} onClick={() => go('#/deadlines')}>
              <Icon name="calendar" /> Deadlines
              {openDeadlines.length ? (
                <span style={{ marginLeft: 'auto', fontSize: 11, color: '#7db0ff' }}>{openDeadlines.length}</span>
              ) : null}
            </button>
            <button className={cx('nav-item', route.name === 'settings' && 'active')} onClick={() => go('#/settings')}>
              <Icon name="settings" /> Settings
            </button>

            {cases.length ? (
              <>
                <div className="nav-label" style={{ marginTop: 12 }}>
                  Recent
                </div>
                {cases.slice(0, 6).map((c) => (
                  <button
                    key={c.id}
                    className={cx('nav-item', route.name === 'case' && route.id === c.id && 'active')}
                    onClick={() => go(`#/case/${c.id}/overview`)}
                    title={c.title}
                  >
                    <span
                      style={{
                        overflow: 'hidden',
                        textOverflow: 'ellipsis',
                        whiteSpace: 'nowrap',
                        fontSize: 13,
                      }}
                    >
                      {c.title}
                    </span>
                  </button>
                ))}
              </>
            ) : null}
          </nav>

          <div className="sidebar-foot">
            <div style={{ display: 'flex', alignItems: 'center', gap: 6, marginBottom: 6 }}>
              <Icon name="shield" size={13} /> On this device only
            </div>
            <div style={{ marginBottom: 8 }}>
              {provider ? `${provider.name}${settings.model ? ' · ' + settings.model : ''}` : 'No model provider yet'}
            </div>
            <button className="nav-item" style={{ padding: '4px 0', fontSize: 12 }} onClick={() => go('#/settings')}>
              {provider ? 'Change provider' : 'Add a provider'}
            </button>
          </div>
        </aside>

        <main className="main">
          <div className="topbar">
            <div className="row" style={{ gap: 10 }}>
              <button className="icon-btn" aria-label="Menu" onClick={() => setNavOpen(true)}>
                <Icon name="menu" />
              </button>
              <span style={{ fontFamily: 'var(--serif)', fontWeight: 600, fontSize: 17 }}>Pro Se Desk</span>
            </div>
            <Badge tone="plain">{todayISO()}</Badge>
          </div>

          {route.name === 'dashboard' ? (
            <Dashboard
              cases={cases}
              deadlines={deadlines}
              docCount={docCount}
              onOpen={(id) => go(`#/case/${id}/overview`)}
              onChanged={refresh}
            />
          ) : null}

          {route.name === 'deadlines' ? (
            <DeadlinesPage
              deadlines={deadlines}
              cases={cases}
              onOpen={(id) => go(`#/case/${id}/deadlines`)}
              onChanged={refresh}
            />
          ) : null}

          {route.name === 'settings' ? <SettingsPage settings={settings} onChanged={refresh} /> : null}

          {route.name === 'case' ? (
            <CasePage
              caseId={route.id}
              tab={route.tab}
              docId={route.docId}
              settings={settings}
              provider={provider}
              onTab={(tab) => go(`#/case/${route.id}/${tab}`)}
              onBack={() => go('#/')}
              onRefresh={refresh}
              onOpenDoc={(docId) => go(`#/case/${route.id}/documents/${docId}`)}
            />
          ) : null}
        </main>

        <nav className="mobile-nav">
          <button className={cx(route.name === 'dashboard' && 'active')} onClick={() => go('#/')}>
            <Icon name="folder" /> Cases
          </button>
          <button className={cx(route.name === 'deadlines' && 'active')} onClick={() => go('#/deadlines')}>
            <Icon name="calendar" /> Dates
          </button>
          <button className={cx(route.name === 'settings' && 'active')} onClick={() => go('#/settings')}>
            <Icon name="settings" /> Settings
          </button>
          <button onClick={() => setNavOpen(true)}>
            <Icon name="menu" /> Menu
          </button>
        </nav>
      </div>
    </ToastProvider>
  );
}

function DeadlinesPage({
  deadlines,
  cases,
  onOpen,
  onChanged,
}: {
  deadlines: DeadlineRecord[];
  cases: CaseRecord[];
  onOpen: (id: string) => void;
  onChanged: () => void;
}) {
  const open = deadlines.filter((d) => !d.done);
  const overdue = open.filter((d) => daysUntil(d.dueDate) < 0);
  const week = open.filter((d) => daysUntil(d.dueDate) >= 0 && daysUntil(d.dueDate) <= 7);
  const later = open.filter((d) => daysUntil(d.dueDate) > 7);
  const caseTitle = (id: string) => cases.find((c) => c.id === id)?.title || 'Case';

  const group = (title: string, rows: DeadlineRecord[], tone: 'danger' | 'warn' | 'plain') => (
    <Card title={title} action={<Badge tone={tone}>{rows.length}</Badge>}>
      {rows.length === 0 ? (
        <p className="hint" style={{ margin: 0 }}>
          Nothing here.
        </p>
      ) : (
        <div className="list">
          {rows.map((d) => (
            <div key={d.id} className="item">
              <button
                className="icon-btn"
                onClick={async () => {
                  await put('deadlines', { ...d, done: true });
                  onChanged();
                }}
                aria-label="Mark done"
              >
                <Icon name="check" />
              </button>
              <div className="item-main">
                <div className="item-title">{d.title}</div>
                <div className="item-sub">{caseTitle(d.caseId)}</div>
              </div>
              <Badge tone={tone}>{formatDate(d.dueDate)}</Badge>
              <button className="icon-btn" onClick={() => onOpen(d.caseId)} aria-label="Open case">
                <Icon name="arrow" />
              </button>
              <button
                className="icon-btn"
                onClick={async () => {
                  await remove('deadlines', d.id);
                  onChanged();
                }}
                aria-label="Delete"
              >
                <Icon name="trash" />
              </button>
            </div>
          ))}
        </div>
      )}
    </Card>
  );

  return (
    <>
      <div className="page-head">
        <div>
          <div className="eyebrow">Calendar</div>
          <h1>All deadlines</h1>
          <p className="sub">Every open date across your cases. The court’s rules and orders control the real date.</p>
        </div>
        <Button variant="ghost" onClick={() => onChanged()}>
          Refresh
        </Button>
      </div>
      <div className="stack">
        {group('Overdue', overdue, 'danger')}
        {group('Next 7 days', week, 'warn')}
        {group('Later', later, 'plain')}
        <div className="notice warn">{NOT_LEGAL_ADVICE}</div>
      </div>
    </>
  );
}
