import { useEffect, useMemo, useRef, useState } from 'react';
import { api } from '../../api/client';
import { Icon } from '../../components/Icon';
import type { McpServer } from '../../domain/mcps';
import type { StorageConnection } from '../../domain/storage';
import type { Provider, Source } from '../../domain/model';
import { useT } from '../../i18n/i18n';
import { problemMessage } from '../../i18n/problems';
import { STORAGE_HREF, exploreHref, settingsHref } from '../../navigation';
import { AddMenu } from '../add-source/AddMenu';
import { PlaudDialog } from '../add-source/PlaudDialog';
import { SignInAgainDialog } from '../add-source/SignInAgainDialog';
import { providerName } from '../add-source/providerText';
import { UploadDialog } from '../add-source/UploadDialog';
import { McpSourceCard } from './McpSourceCard';
import { SourceCard } from './SourceCard';
import { SourceExplorer } from './SourceExplorer';
import { StorageSourceCard } from './StorageSourceCard';
import { StorageView } from './StorageView';
import { useWorkspace } from './useWorkspace';

type OpenDialog =
  | { kind: 'upload'; existing?: Source }
  | { kind: 'plaud' }
  | { kind: 'sign-in-again'; source: Source; accountLabel: string }
  | null;
/** How often "Checked 2 min ago" is brought up to date while the page is open. */
const CLOCK_TICK_MS = 30_000;

/**
 * Sources (ADR 0035): what ConXist keeps a copy of, oldest first, and the connections that play Source, read live; one
 * of those opens its view beside the list, and so does the workspace's storage (ADR 0036). Uploads and Plaud
 * recordings are added from here.
 */
export function SourcesPage({ explore, storage: exploringStorage = false }: { explore: string | null; storage?: boolean }) {
  const t = useT();
  const { state, retry, refresh } = useWorkspace();
  const [mcps, setMcps] = useState<McpServer[] | 'loading' | 'error'>('loading');
  const loadMcps = () => {
    setMcps('loading');
    api.mcps().then((servers) => setMcps(servers.filter((server) => server.roles.includes('SOURCE'))
      .sort((a, b) => a.name.localeCompare(b.name))), () => setMcps('error'));
  };
  useEffect(loadMcps, []);
  const [storage, setStorage] = useState<StorageConnection | null>(null);
  useEffect(() => {
    let current = true;
    // Storage shows only once it is known to be connected; without it the lane is left out.
    api.storage().then((found) => { if (current) setStorage(found ?? null); }, () => { if (current) setStorage(null); });
    return () => { current = false; };
  }, []);
  const [dialog, setDialog] = useState<OpenDialog>(null);
  const [addMenuOpen, setAddMenuOpen] = useState(false);
  const [syncing, setSyncing] = useState<string | null>(null);
  const [imported, setImported] = useState<Record<string, number>>({});
  const [problems, setProblems] = useState<Record<string, string>>({});
  const [now, setNow] = useState(() => new Date());

  // Closing a source's view sends focus back to the Open link it came from.
  const explored = useRef(explore);
  useEffect(() => {
    const before = explored.current;
    explored.current = explore;
    if (before && !explore) document.querySelector<HTMLAnchorElement>(`a[href="${exploreHref(before)}"]`)?.focus();
  }, [explore]);
  const wasStorage = useRef(exploringStorage);
  useEffect(() => {
    if (wasStorage.current && !exploringStorage) document.querySelector<HTMLAnchorElement>(`a[href="${STORAGE_HREF}"]`)?.focus();
    wasStorage.current = exploringStorage;
  }, [exploringStorage]);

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
          <h1>{t('sources.error.title')}</h1>
          <p>{t('sources.error.body')}</p>
          <button type="button" className="btn primary" onClick={() => { retry(); loadMcps(); }}>{t('sources.retry')}</button>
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
  // With storage connected, files are uploaded there, and agents read the folders turned on (ADR 0038).
  const sources = [...state.sources].filter((source) => !storage || source.provider !== 'UPLOAD')
    .sort((a, b) => a.addedAt.localeCompare(b.addedAt));
  const providers = storage ? state.providers.filter((provider) => provider.provider !== 'UPLOAD') : state.providers;
  const live = Array.isArray(mcps) ? mcps : [];

  return (
    <section className="page sources-page" aria-labelledby="sources-title">
      <div className="page-h">
        <h1 id="sources-title">{t('sources.title')}</h1>
        <AddMenu providers={providers} onChoose={chooseProvider} open={addMenuOpen} onOpenChange={setAddMenuOpen} />
        <p>{t('sources.page.lead')}</p>
      </div>
      <div className={`home-layout${explore || (exploringStorage && storage) ? ' exploring' : ''}`}>
        <div className="source-groups">
          {sources.length === 0 && Array.isArray(mcps) && mcps.length === 0 && !storage ? (
            <button type="button" className="empty empty-action" aria-haspopup="true" aria-expanded={addMenuOpen}
              onClick={() => setAddMenuOpen(true)}>
              <span className="nico"><Icon name="plus" /></span>
              <span className="empty-title">{t('sources.empty.title')}</span>
              <span className="empty-body">{t('sources.empty.body')}</span>
            </button>
          ) : (
            <>
              {sources.length > 0 && (
                <section className="lane" aria-labelledby="sources-kept">
                  <div className="lane-h"><h2 id="sources-kept">{t('sources.kept.title')}</h2><p>{t('sources.kept.lead')}</p></div>
                  <div className="lane-nodes source-nodes">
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
                </section>
              )}
              <section className="lane" aria-labelledby="sources-live">
                <div className="lane-h"><h2 id="sources-live">{t('sources.live.title')}</h2><p>{t('sources.live.lead')}</p></div>
                {live.length > 0 && (
                  <div className="lane-nodes source-nodes">
                    {live.map((server) => <McpSourceCard key={server.id} server={server} open={server.id === explore} />)}
                  </div>
                )}
                {mcps === 'loading' && <p className="muted" role="status"><Icon name="sync" size={16} /> {t('sources.loading')}</p>}
                {mcps === 'error' && (
                  <p className="alert error" role="alert">
                    <Icon name="alert" size={18} /><span className="grow">{t('sources.error.title')}</span>
                    <button type="button" className="btn sm" onClick={loadMcps}>{t('sources.retry')}</button>
                  </p>
                )}
                {Array.isArray(mcps) && mcps.length === 0 && (
                  <p className="lane-note">{t('sources.live.empty')} <a href={settingsHref('mcps')}>{t('sources.live.add')}</a></p>
                )}
              </section>
              {storage && (
                <section className="lane" aria-labelledby="sources-storage">
                  <div className="lane-h"><h2 id="sources-storage">{t('sources.storage.title')}</h2><p>{t('sources.storage.lead')}</p></div>
                  <div className="lane-nodes source-nodes"><StorageSourceCard storage={storage} open={exploringStorage} /></div>
                </section>
              )}
            </>
          )}
        </div>
        {explore && <SourceExplorer key={explore} serverId={explore} />}
        {!explore && exploringStorage && storage && (
          <StorageView storage={storage} onChanged={refresh} />
        )}
      </div>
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
