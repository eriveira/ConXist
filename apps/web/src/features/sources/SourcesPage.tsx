import { useEffect, useMemo, useState } from 'react';
import { api } from '../../api/client';
import { Icon } from '../../components/Icon';
import type { McpServer } from '../../domain/mcps';
import type { Provider, Source } from '../../domain/model';
import { useT } from '../../i18n/i18n';
import { problemMessage } from '../../i18n/problems';
import { AddMenu } from '../add-source/AddMenu';
import { PlaudDialog } from '../add-source/PlaudDialog';
import { SignInAgainDialog } from '../add-source/SignInAgainDialog';
import { providerName } from '../add-source/providerText';
import { UploadDialog } from '../add-source/UploadDialog';
import { settingsHref } from '../../navigation';
import { McpSourceCard } from './McpSourceCard';
import { SourceCard } from './SourceCard';
import { useWorkspace } from './useWorkspace';

type OpenDialog =
  | { kind: 'upload'; existing?: Source }
  | { kind: 'plaud' }
  | { kind: 'sign-in-again'; source: Source; accountLabel: string }
  | null;
/** How often "Checked 2 min ago" is brought up to date while the page is open. */
const CLOCK_TICK_MS = 30_000;

/**
 * The Sources page: what the workspace reads. Sources ConXist keeps a copy of, oldest first with the Add source menu,
 * then the MCP servers it reads live, each with its own view when ConXist has one (ADR 0029).
 */
export function SourcesPage() {
  const t = useT();
  const { state, retry, refresh } = useWorkspace();
  const [mcps, setMcps] = useState<McpServer[] | 'loading' | 'error'>('loading');
  const loadMcps = () => {
    setMcps('loading');
    api.mcps().then((servers) => setMcps([...servers].sort((a, b) => a.name.localeCompare(b.name))), () => setMcps('error'));
  };
  useEffect(loadMcps, []);
  const [dialog, setDialog] = useState<OpenDialog>(null);
  const [addMenuOpen, setAddMenuOpen] = useState(false);
  const [syncing, setSyncing] = useState<string | null>(null);
  const [imported, setImported] = useState<Record<string, number>>({});
  const [problems, setProblems] = useState<Record<string, string>>({});
  const [now, setNow] = useState(() => new Date());

  useEffect(() => {
    const timer = window.setInterval(() => setNow(new Date()), CLOCK_TICK_MS);
    return () => window.clearInterval(timer);
  }, []);

  const labels = useMemo(() => new Map(
    state.status === 'ready' ? state.providers.map((provider) => [provider.provider, providerName(provider, t)]) : [],
  ), [state, t]);

  if (state.status === 'loading') {
    return <div className="page-state" role="status"><Icon name="sync" /> {t('sources.loading')}</div>;
  }
  if (state.status === 'error') {
    return (
      <div className="page-state" role="alert">
        <div className="panel">
          <h2>{t('sources.error.title')}</h2>
          <p>{t('sources.error.body')}</p>
          <button type="button" className="btn primary" onClick={retry}>{t('sources.retry')}</button>
        </div>
      </div>
    );
  }

  async function sync(source: Source) {
    setSyncing(source.id);
    setProblems(({ [source.id]: _cleared, ...rest }) => rest);
    try {
      const result = await api.sync(source.id);
      setImported((current) => ({ ...current, [source.id]: result.imported }));
    } catch (error) {
      setProblems((current) => ({ ...current, [source.id]: problemMessage(error, t) }));
    } finally {
      setSyncing(null);
      setNow(new Date());
      refresh();
    }
  }

  const chooseProvider = (provider: Provider) =>
    setDialog(provider.provider === 'PLAUD' ? { kind: 'plaud' } : { kind: 'upload' });
  const sources = [...state.sources].sort((a, b) => a.addedAt.localeCompare(b.addedAt));

  return (
    <section className="page" aria-labelledby="sources-title">
      <div className="page-h">
        <h1 id="sources-title">{t('sources.title')}</h1>
        <AddMenu providers={state.providers} onChoose={chooseProvider} open={addMenuOpen} onOpenChange={setAddMenuOpen} />
        <p>{t('sources.lead')}</p>
      </div>
      <section className="src-group" aria-labelledby="sources-kept">
      <div className="src-group-h"><h2 id="sources-kept">{t('sources.kept.title')}</h2><p>{t('sources.kept.lead')}</p></div>
      {sources.length === 0 ? (
        <button type="button" className="empty empty-action" aria-haspopup="true" aria-expanded={addMenuOpen}
          onClick={() => setAddMenuOpen(true)}>
          <span className="nico"><Icon name="plus" /></span>
          <span className="empty-title">{t('sources.empty.title')}</span>
          <span className="empty-body">{t('sources.empty.body')}</span>
        </button>
      ) : (
        <div className="grid">
          {sources.map((source) => (
            <SourceCard
              key={source.id}
              source={source}
              label={labels.get(source.provider) ?? source.provider}
              documentCount={state.documentCounts[source.id] ?? 0}
              connection={state.connections[source.id]}
              syncing={syncing === source.id}
              lastImported={imported[source.id] ?? null}
              syncProblem={problems[source.id] ?? null}
              now={now}
              onAddFiles={source.provider === 'UPLOAD' ? () => setDialog({ kind: 'upload', existing: source }) : undefined}
              onSync={source.provider === 'PLAUD' && state.connections[source.id] ? () => void sync(source) : undefined}
              onSignInAgain={() => setDialog({ kind: 'sign-in-again', source, accountLabel: state.connections[source.id]?.label ?? source.accountLabel })}
            />
          ))}
        </div>
      )}
      </section>
      <section className="src-group" aria-labelledby="sources-live">
        <div className="src-group-h"><h2 id="sources-live">{t('sources.live.title')}</h2><p>{t('sources.live.lead')}</p></div>
        {mcps === 'loading' && <p className="muted" role="status"><Icon name="sync" size={16} /> {t('sources.loading')}</p>}
        {mcps === 'error' && (
          <p className="alert error" role="alert">
            <Icon name="alert" size={18} /><span className="grow">{t('sources.error.title')}</span>
            <button type="button" className="btn sm" onClick={loadMcps}>{t('sources.retry')}</button>
          </p>
        )}
        {Array.isArray(mcps) && mcps.length === 0 && (
          <p className="src-live-empty">
            {t('sources.live.empty')} <a href={settingsHref('mcps')}>{t('sources.live.add')}</a>
          </p>
        )}
        {Array.isArray(mcps) && mcps.length > 0 && (
          <div className="grid">{mcps.map((server) => <McpSourceCard key={server.id} server={server} />)}</div>
        )}
      </section>
      {dialog?.kind === 'upload' && (
        <UploadDialog existing={dialog.existing} onClose={() => setDialog(null)} onCaptured={refresh} />
      )}
      {dialog?.kind === 'plaud' && <PlaudDialog onClose={() => setDialog(null)} onCaptured={refresh} />}
      {dialog?.kind === 'sign-in-again' && (
        <SignInAgainDialog source={dialog.source} accountLabel={dialog.accountLabel}
          onClose={() => setDialog(null)} onCaptured={refresh} />
      )}
    </section>
  );
}
