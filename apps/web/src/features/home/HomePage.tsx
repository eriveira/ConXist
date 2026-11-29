import { useEffect, useMemo, useRef, useState } from 'react';
import { api } from '../../api/client';
import { CutText } from '../../components/CutText';
import { Icon } from '../../components/Icon';
import { type AgentSummary, sortAgents } from '../../domain/agents';
import type { McpServer } from '../../domain/mcps';
import type { Provider, Source } from '../../domain/model';
import type { StorageConnection } from '../../domain/storage';
import { useT } from '../../i18n/i18n';
import { problemMessage } from '../../i18n/problems';
import { AGENTS_HREF, agentHref, exploreHref, settingsHref } from '../../navigation';
import { AddMenu } from '../add-source/AddMenu';
import { PlaudDialog } from '../add-source/PlaudDialog';
import { SignInAgainDialog } from '../add-source/SignInAgainDialog';
import { providerName } from '../add-source/providerText';
import { UploadDialog } from '../add-source/UploadDialog';
import { AgentStatePill } from '../agents/AgentStatePill';
import { McpSourceCard } from '../sources/McpSourceCard';
import { SourceCard } from '../sources/SourceCard';
import { SourceExplorer } from '../sources/SourceExplorer';
import { useWorkspace } from '../sources/useWorkspace';

type OpenDialog =
  | { kind: 'upload'; existing?: Source }
  | { kind: 'plaud' }
  | { kind: 'sign-in-again'; source: Source; accountLabel: string }
  | null;
type Loaded<T> = T[] | 'loading' | 'error';
/** How often "Checked 2 min ago" is brought up to date while the page is open. */
const CLOCK_TICK_MS = 30_000;

/**
 * Home (ADR 0032): the workspace's sources, agents and storage in three lanes. Sources are what ConXist keeps a copy of,
 * oldest first, and the connections that play Source, read live; one of those opens its view beside the lanes. Uploads
 * and Plaud recordings are added from here. How sources reach agents is not wired here yet: each lane stands alone.
 */
export function HomePage({ explore }: { explore: string | null }) {
  const t = useT();
  const { state, retry, refresh } = useWorkspace();
  const [mcps, setMcps] = useState<Loaded<McpServer>>('loading');
  const [agents, setAgents] = useState<Loaded<AgentSummary>>('loading');
  const loadMcps = () => {
    setMcps('loading');
    api.mcps().then((servers) => setMcps(servers.filter((server) => server.roles.includes('SOURCE'))
      .sort((a, b) => a.name.localeCompare(b.name))), () => setMcps('error'));
  };
  const loadAgents = () => {
    setAgents('loading');
    api.agents().then((found) => setAgents(sortAgents(found).filter((agent) => agent.status !== 'ARCHIVED')),
      () => setAgents('error'));
  };
  const [storage, setStorage] = useState<StorageConnection | null | 'loading' | 'error'>('loading');
  const loadStorage = () => {
    setStorage('loading');
    api.storage().then((found) => setStorage(found ?? null), () => setStorage('error'));
  };
  useEffect(loadStorage, []);
  useEffect(loadMcps, []);
  useEffect(loadAgents, []);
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
          <button type="button" className="btn primary" onClick={() => { retry(); loadMcps(); loadAgents(); loadStorage(); }}>{t('sources.retry')}</button>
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
  const live = Array.isArray(mcps) ? mcps : [];

  return (
    <section className="page home-page" aria-labelledby="home-title">
      <div className="page-h">
        <h1 id="home-title">{t('home.title')}</h1>
        <AddMenu providers={state.providers} onChoose={chooseProvider} open={addMenuOpen} onOpenChange={setAddMenuOpen} />
        <p>{t('home.lead')}</p>
      </div>
      <div className={`home-layout${explore ? ' exploring' : ''}`}>
        <div className="lanes">
          <section className="lane" aria-labelledby="lane-sources">
            <div className="lane-h"><h2 id="lane-sources">{t('home.sources')}</h2><p>{t('home.sources.lead')}</p></div>
            {sources.length === 0 && Array.isArray(mcps) && mcps.length === 0 ? (
              <button type="button" className="empty empty-action" aria-haspopup="true" aria-expanded={addMenuOpen}
                onClick={() => setAddMenuOpen(true)}>
                <span className="nico"><Icon name="plus" /></span>
                <span className="empty-title">{t('sources.empty.title')}</span>
                <span className="empty-body">{t('sources.empty.body')}</span>
              </button>
            ) : (
              <div className="lane-nodes">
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
            {Array.isArray(mcps) && mcps.length === 0 && sources.length > 0 && (
              <p className="lane-note">{t('sources.live.empty')} <a href={settingsHref('mcps')}>{t('sources.live.add')}</a></p>
            )}
          </section>

          <section className="lane" aria-labelledby="lane-agents">
            <div className="lane-h"><h2 id="lane-agents">{t('home.agents')}</h2><p>{t('home.agents.lead')}</p></div>
            {agents === 'loading' && <p className="muted" role="status"><Icon name="sync" size={16} /> {t('agents.loading')}</p>}
            {agents === 'error' && (
              <p className="alert error" role="alert">
                <Icon name="alert" size={18} /><span className="grow">{t('sources.error.title')}</span>
                <button type="button" className="btn sm" onClick={loadAgents}>{t('sources.retry')}</button>
              </p>
            )}
            {Array.isArray(agents) && agents.length === 0 && (
              <p className="lane-note">{t('home.agents.none')} <a href={AGENTS_HREF}>{t('home.agents.create')}</a></p>
            )}
            {Array.isArray(agents) && agents.length > 0 && (
              <ul className="lane-nodes lane-list">
                {agents.map((agent) => (
                  <li key={agent.id}>
                    <a className="node home-node" href={agentHref(agent.id)}>
                      <span className="nico"><Icon name="agents" /></span>
                      <span className="ntext grow">
                        <span className="home-node-top"><b className="ntitle">{agent.name}</b><AgentStatePill agent={agent} /></span>
                        {agent.purpose && <span className="nsub two-lines">{agent.purpose}</span>}
                      </span>
                    </a>
                  </li>
                ))}
              </ul>
            )}
          </section>

          <section className="lane" aria-labelledby="lane-storage">
            <div className="lane-h"><h2 id="lane-storage">{t('home.storage')}</h2><p>{t('home.storage.lead')}</p></div>
            {storage === 'loading' && <p className="muted" role="status"><Icon name="sync" size={16} /> {t('sources.loading')}</p>}
            {storage === 'error' && (
              <p className="alert error" role="alert">
                <Icon name="alert" size={18} /><span className="grow">{t('storage.col.error')}</span>
                <button type="button" className="btn sm" onClick={loadStorage}>{t('sources.retry')}</button>
              </p>
            )}
            {(storage === null || typeof storage === 'object') && (
            <div className="lane-nodes">
              <article className="node" aria-labelledby="storage-node">
                <div className="nhead">
                  <span className="nico"><Icon name="storage" /></span>
                  <div className="ntext">
                    <div className="ncat">{t(storage ? 'home.storage.r2Kind' : 'home.storage.kind')}</div>
                    <h3 id="storage-node" className="ntitle">{storage ? storage.name : t('home.storage.conxist')}</h3>
                    <CutText className="nsub" text={storage ? t('home.storage.r2What', { place: storage.place })
                      : t('home.storage.conxistWhat')} />
                  </div>
                </div>
              </article>
            </div>
            )}
          </section>
        </div>
        {explore && <SourceExplorer key={explore} serverId={explore} />}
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
