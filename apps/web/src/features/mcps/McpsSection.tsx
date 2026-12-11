import { useCallback, useEffect, useRef, useState } from 'react';
import { api } from '../../api/client';
import { Icon } from '../../components/Icon';
import { asToolServer, type Integration } from '../../domain/integrations';
import { allowedTools, hostOf, type McpServer, serverUsers } from '../../domain/mcps';
import type { StorageConnection } from '../../domain/storage';
import { type Translate, useT } from '../../i18n/i18n';
import type { MessageKey } from '../../i18n/messages';
import { AGENTS_HREF, integrationHref, mcpHref, settingsHref, useMcpServerId, useStorageSettings } from '../../navigation';
import { summary as apiSummary } from '../integrations/IntegrationsSection';
import { ErrorState, LoadingState, SettingsCard } from '../../components/SettingsParts';
import { AddMcpDialog } from './AddMcpDialog';
import { type Connection, ConnectionsBoard } from './ConnectionsBoard';
import { McpServerPage } from './McpServerPage';
import { R2Dialog } from './R2Dialog';
import { StorageAgentsPage } from './StorageAgentsPage';
import { StorageCard } from './StorageCard';

type ListState =
  | { status: 'loading' } | { status: 'error' }
  | { status: 'ready'; servers: McpServer[]; apis: Integration[]; storage: StorageConnection | null | 'error' };
type Notice = { kind: 'added' | 'removed'; name: string } | { kind: 'roles'; name: string; roles: string } | { kind: 'stored'; place: string } | { kind: 'unstored' } | null;

const byName = (a: McpServer, b: McpServer) => a.name.localeCompare(b.name, undefined, { sensitivity: 'base' });

/**
 * Settings › Connections (ADR 0032): what this workspace is connected to, on a board by role, and one connection's page
 * at #/settings/mcps/{id}. APIs added before ADR 0030 show among the tools and open at #/settings/integrations/{id}.
 */
export function McpsSection() {
  const t = useT();
  const serverId = useMcpServerId();
  const storagePage = useStorageSettings();
  const [state, setState] = useState<ListState>({ status: 'loading' });
  const [adding, setAdding] = useState(false);
  const [storing, setStoring] = useState<'add' | 'card' | null>(null);
  // The Add button, where focus goes back when a dialog opened from it closes.
  const addButton = useRef<HTMLButtonElement>(null);
  const [notice, setNotice] = useState<Notice>(null);

  const load = useCallback(async () => {
    setState({ status: 'loading' });
    try {
      // APIs show only when there are any; the board still works when they can't be read.
      const [servers, apis, storage] = await Promise.all([api.mcps(), api.integrations().catch(() => [] as Integration[]),
        api.storage().catch(() => 'error' as const)]);
      setState({ status: 'ready', servers: servers.sort(byName), apis, storage: storage ?? null });
    } catch {
      setState({ status: 'error' });
    }
  }, []);

  useEffect(() => { void load(); }, [load, serverId, storagePage]);

  const servers = state.status === 'ready' ? state.servers : [];
  const apis = state.status === 'ready' ? state.apis : [];
  const loaded = state.status === 'ready' ? state.storage : null;
  const storage = loaded === 'error' ? null : loaded;

  if (storagePage) return <StorageAgentsPage />;
  if (serverId) {
    return (
      <McpServerPage serverId={serverId}
        onRemoved={(server) => { setNotice({ kind: 'removed', name: server.name }); window.location.hash = settingsHref('mcps'); }} />
    );
  }

  function added(server: McpServer) {
    setAdding(false);
    // A connection that only gained a role (Bitbucket through Atlassian, ADR 0065) says so, not that it was added.
    if (servers.some((other) => other.id === server.id)) {
      setState({ status: 'ready', apis, storage, servers: servers.map((other) => (other.id === server.id ? server : other)) });
      setNotice({ kind: 'roles', name: server.name, roles: server.roles.map((role) => t(`conn.role.${role}` as MessageKey)).join(', ') });
      return;
    }
    setState({ status: 'ready', apis, storage, servers: [...servers.filter((other) => other.id !== server.id), server].sort(byName) });
    setNotice({ kind: 'added', name: server.name });
  }

  const changed = (server: McpServer) => {
    setNotice(null);
    setState({ status: 'ready', apis, storage, servers: servers.map((other) => (other.id === server.id ? server : other)) });
  };
  // Opened from the Add list, whose dialog is gone: focus goes back to Add. From the card, the dialog returns it there.
  const closeStorage = () => {
    const from = storing;
    setStoring(null);
    if (from === 'add') window.setTimeout(() => addButton.current?.focus(), 0);
  };
  const stored = (next: StorageConnection | null) => setState({ status: 'ready', apis, servers, storage: next });
  const connections: Connection[] = [
    ...servers.map((server) => ({ server, api: false, summary: summary(server, t), href: mcpHref(server.id) })),
    ...apis.map((integration) => ({ server: asToolServer(integration), api: true, summary: apiSummary(integration, t),
      href: integrationHref(integration.id) })),
  ].sort((a, b) => byName(a.server, b.server));

  const add = (
    <button ref={addButton} type="button" className="btn primary sm" onClick={() => { setNotice(null); setAdding(true); }}>
      <Icon name="plus" size={16} /> {t('mcp.add')}
    </button>
  );

  return (
    <SettingsCard id="settings-mcps" title={t('settings.mcps')}
      action={state.status === 'ready' && (connections.length > 0 || storage || loaded === 'error') && add}>
      <p className="save-status" role="status">
        {notice && (
          <>
            <Icon name="check" size={16} />{' '}
            {notice.kind === 'stored' ? t('storage.connected', { place: notice.place })
              : notice.kind === 'roles' ? t('conn.roles.saved', { name: notice.name, roles: notice.roles })
              : notice.kind === 'unstored' ? t('storage.disconnected')
                : t(notice.kind === 'added' ? 'mcp.added' : 'mcp.removed', { name: notice.name })}
            {notice.kind === 'added' && <> <a href={AGENTS_HREF}>{t('mcp.useInAgent')}</a></>}
          </>
        )}
      </p>
      {state.status === 'loading' && <LoadingState />}
      {state.status === 'error' && <ErrorState onRetry={() => void load()} />}
      {state.status === 'ready' && connections.length === 0 && !storage && loaded !== 'error' && (
        <div className="topics-empty">
          <h3>{t('mcp.empty.title')}</h3>
          <p>{t('mcp.empty.body')}</p>
          <p className="mcp-empty-add">{add}</p>
        </div>
      )}
      {(connections.length > 0 || storage || loaded === 'error') && (
        <ConnectionsBoard connections={connections} onChanged={changed}
          storage={loaded === 'error' ? (
            <li className="conn-col-empty" role="alert">{t('storage.col.error')}{' '}
              <button type="button" className="link" onClick={() => void load()}>{t('settings.retry')}</button></li>
          ) : storage && (
            <StorageCard storage={storage} onSwitch={() => { setNotice(null); setStoring('card'); }} onChanged={stored}
              onDisconnected={() => { stored(null); setNotice({ kind: 'unstored' }); addButton.current?.focus(); }} />
          )} />
      )}
      {adding && (
        <AddMcpDialog onClose={() => setAdding(false)} onAdded={added}
          onStorage={() => { setAdding(false); setStoring('add'); }} />
      )}
      {storing && (
        <R2Dialog current={storage} onClose={closeStorage}
          onConnected={(next) => { closeStorage(); stored(next); setNotice({ kind: 'stored', place: next.place }); }} />
      )}
    </SettingsCard>
  );
}

/** Where it is, how ConXist signs in, how many tools agents may use, and who uses them. */
export function summary(server: McpServer, t: Translate): string {
  const users = serverUsers(server);
  return [
    hostOf(server.address),
    t(`mcp.auth.${server.auth}`),
    t('mcp.allowedCount', { count: allowedTools(server).length, total: server.tools.length }),
    users.length ? t('mcp.usedBy', { names: users.join(', ') }) : t('mcp.unused'),
  ].join(' · ');
}
