import { type FormEvent, useCallback, useEffect, useId, useState } from 'react';
import { api } from '../../api/client';
import { Icon } from '../../components/Icon';
import { Pill } from '../../components/Pill';
import type { McpTool } from '../../domain/mcps';
import type { Source } from '../../domain/model';
import {
  type AgentStorageFolder, type AgentStorageSettings, folderPath, type StorageConnection, type StorageToolId,
} from '../../domain/storage';
import { useT } from '../../i18n/i18n';
import { problemMessage } from '../../i18n/problems';
import { settingsHref } from '../../navigation';
import { ErrorState, LoadingState, SavedStatus } from '../settings/SettingsParts';
import { McpLogo, McpToolTable } from './McpParts';

type State =
  | { status: 'loading' } | { status: 'error' } | { status: 'none' }
  | { status: 'ready'; storage: StorageConnection; settings: AgentStorageSettings; sources: Source[] };

/**
 * The workspace's storage in Settings › Connections (ADR 0037): the storage tools agents may use, and the folders they
 * may reach, the most any agent gets. Each agent picks its own folders inside these on its page. A source's folder can
 * only be read; ConXist's own folder is never offered. What an agent uses stays until it is taken off that agent.
 */
export function StorageAgentsPage() {
  const t = useT();
  const [state, setState] = useState<State>({ status: 'loading' });
  const [busy, setBusy] = useState<string | null>(null);
  const [saved, setSaved] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);

  const load = useCallback(async () => {
    setState({ status: 'loading' });
    try {
      const storage = await api.storage();
      if (!storage) {
        setState({ status: 'none' });
        return;
      }
      const [settings, sources] = await Promise.all([api.agentStorage(), api.sources().catch(() => [] as Source[])]);
      setState({ status: 'ready', storage, settings, sources });
    } catch {
      setState({ status: 'error' });
    }
  }, []);
  useEffect(() => { void load(); }, [load]);

  const back = <a className="back" href={settingsHref('mcps')}><Icon name="back" size={16} /> {t('mcp.back')}</a>;
  if (state.status === 'loading') return <section className="settings-card">{back}<LoadingState /></section>;
  if (state.status === 'error') return <section className="settings-card">{back}<ErrorState onRetry={() => void load()} /></section>;
  if (state.status === 'none') {
    return <section className="settings-card">{back}<p className="alert info"><Icon name="alert" /> {t('storage.agents.none')}</p></section>;
  }
  const { storage, settings, sources } = state;

  async function change(key: string, step: () => Promise<AgentStorageSettings>) {
    if (busy || state.status !== 'ready') return;
    setBusy(key);
    setSaved(false);
    setProblem(null);
    try {
      const next = await step();
      setState({ ...state, settings: next });
      setSaved(true);
    } catch (error) {
      setProblem(problemMessage(error, t));
    } finally {
      setBusy(null);
    }
  }

  const allowed = new Set<string>(settings.tools.filter((tool) => tool.allowed).map((tool) => tool.tool));
  const tools: McpTool[] = settings.tools.map((tool) => ({
    name: tool.tool, title: t(`storage.tool.${tool.tool}`), description: t(`storage.tool.${tool.tool}.about`),
    readOnly: !tool.changesThings, allowed: tool.allowed,
    usedBy: tool.usedBy.map((agentName) => ({ agentId: agentName, agentName, where: 'DRAFT', archived: false })),
  }));
  const toggle = (tool: McpTool) => {
    const next = new Set(allowed);
    if (next.has(tool.name)) next.delete(tool.name);
    else next.add(tool.name);
    void change(tool.name, () => api.setAgentStorageTools(settings.tools.map((each) => each.tool)
      .filter((id): id is StorageToolId => next.has(id))));
  };

  return (
    <section className="settings-card" aria-labelledby="storage-agents-title">
      {back}
      <div className="mcp-head">
        <McpLogo name="R2" icon={null} />
        <h2 id="storage-agents-title">{storage.name}</h2>
      </div>
      <p className="lead mcp-address">{t('storage.agents.lead', { place: storage.place })}</p>
      <div className="models-head">
        <h3>{t('mcp.page.tools')}</h3>
        <span className="muted">{t('mcp.page.toolsCount', { total: tools.length, count: allowed.size })}</span>
        <SavedStatus saved={saved && !busy} />
      </div>
      {problem && <p className="alert error" role="alert"><Icon name="alert" /> {problem}</p>}
      <McpToolTable server={storage} tools={tools} allowed={allowed} busy={busy} onToggle={toggle}
        words={{
          changesNote: t('storage.tool.changesNote'),
          warnBody: t('storage.warn.body'),
          warnUndo: t('storage.warn.undo', { place: storage.place }),
        }} />
      <StorageFolders folders={settings.folders} sources={sources} busy={busy}
        onSet={(path, writable) => change(`folder:${path}`, () => api.setAgentStorageFolder(path, writable))}
        onRemove={(path) => change(`folder:${path}`, () => api.removeAgentStorageFolder(path))} />
    </section>
  );
}

/** The folders agents may reach, each with whether they may write there, and a way to add one. */
function StorageFolders({ folders, sources, busy, onSet, onRemove }: {
  folders: AgentStorageFolder[]; sources: Source[]; busy: string | null;
  onSet: (path: string, writable: boolean) => Promise<void>; onRemove: (path: string) => Promise<void>;
}) {
  const t = useT();
  const heading = useId();
  const typedId = useId();
  const sourceId = useId();
  const [typed, setTyped] = useState('');
  const [writable, setWritable] = useState(true);
  const [source, setSource] = useState('');
  const taken = new Set(folders.map((folder) => folder.path));
  const offered = sources.filter((one) => one.provider === 'UPLOAD' && !taken.has(`${one.id}/`));
  const path = folderPath(typed);

  function addTyped(event: FormEvent) {
    event.preventDefault();
    if (!path || busy) return;
    void onSet(path, writable).then(() => setTyped(''));
  }

  return (
    <section className="storage-folders" aria-labelledby={heading}>
      <h3 id={heading}>{t('storage.agents.folders')}</h3>
      <p className="hint">{t('storage.agents.folders.lead')}</p>
      {folders.length === 0 ? <p className="muted">{t('storage.agents.folders.none')}</p> : (
        <ul className="storage-folder-list">
          {folders.map((folder) => {
            const name = folder.source ? t('storage.agents.sourceFolder', { name: folder.source }) : folder.path;
            const used = folder.usedBy.length > 0;
            return (
              <li key={folder.path} aria-busy={busy === `folder:${folder.path}` || undefined}>
                <span className="grow">
                  <span className="vendor-name">{folder.source ? name : <span className="mono">{folder.path}</span>}</span>
                  <small className="muted">
                    {used ? t('storage.agents.folder.usedBy', { names: folder.usedBy.join(', ') }) : t('storage.agents.folder.unused')}
                  </small>
                </span>
                <span className="storage-folder-modes">
                  {folder.source ? <Pill tone="info">{t('storage.agents.readOnly')}</Pill> : (<>
                    <Pill tone="live">{t('storage.agents.read')}</Pill>
                    <label className="check-inline">
                      <input type="checkbox" checked={folder.writable} aria-disabled={Boolean(busy) || undefined}
                        aria-label={t('storage.agents.writeLabel', { name })}
                        onChange={() => { if (!busy) void onSet(folder.path, !folder.writable); }} />
                      {t('storage.agents.write')}
                    </label>
                  </>)}
                </span>
                <button type="button" className="btn sm ghost" aria-disabled={Boolean(busy) || undefined}
                  aria-label={t('storage.agents.removeLabel', { name })}
                  onClick={() => { if (!busy) void onRemove(folder.path); }}>{t('storage.agents.remove')}</button>
              </li>
            );
          })}
        </ul>
      )}
      <form className="storage-folder-add" noValidate onSubmit={addTyped}>
        <div className="field grow">
          <label htmlFor={typedId}>{t('storage.agents.add.folder')}</label>
          <input id={typedId} type="text" value={typed} placeholder="agents/" autoComplete="off" spellCheck={false}
            onChange={(event) => setTyped(event.target.value)} />
        </div>
        <label className="check-inline">
          <input type="checkbox" checked={writable} onChange={() => setWritable(!writable)} />
          {t('storage.agents.add.writable')}
        </label>
        <button type="submit" className="btn sm" disabled={!path} aria-disabled={Boolean(busy) || undefined}>
          {t('storage.agents.add')}
        </button>
      </form>
      {offered.length > 0 && (
        <form className="storage-folder-add" noValidate
          onSubmit={(event) => { event.preventDefault(); if (source && !busy) void onSet(`${source}/`, false).then(() => setSource('')); }}>
          <div className="field grow">
            <label htmlFor={sourceId}>{t('storage.agents.add.source')}</label>
            <select id={sourceId} value={source} onChange={(event) => setSource(event.target.value)}>
              <option value="">{t('storage.agents.add.pick')}</option>
              {offered.map((one) => <option key={one.id} value={one.id}>{one.name}</option>)}
            </select>
          </div>
          <button type="submit" className="btn sm" disabled={!source} aria-disabled={Boolean(busy) || undefined}>
            {t('storage.agents.add')}
          </button>
        </form>
      )}
      <p className="note"><Icon name="info" size={14} /> {t('storage.agents.folders.note')}</p>
    </section>
  );
}
