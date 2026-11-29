import { useCallback, useEffect, useState } from 'react';
import { api } from '../../api/client';
import { Icon } from '../../components/Icon';
import { asToolServer, type Integration } from '../../domain/integrations';
import { allowedTools, hostOf, type McpServer, serverUsers } from '../../domain/mcps';
import { type Translate, useT } from '../../i18n/i18n';
import { AGENTS_HREF, integrationHref, mcpHref, settingsHref, useMcpServerId } from '../../navigation';
import { summary as apiSummary } from '../integrations/IntegrationsSection';
import { ErrorState, LoadingState, SettingsCard } from '../settings/SettingsParts';
import { AddMcpDialog } from './AddMcpDialog';
import { type Connection, ConnectionsBoard } from './ConnectionsBoard';
import { McpServerPage } from './McpServerPage';

type ListState =
  | { status: 'loading' } | { status: 'error' }
  | { status: 'ready'; servers: McpServer[]; apis: Integration[] };
type Notice = { kind: 'added' | 'removed'; name: string } | null;

const byName = (a: McpServer, b: McpServer) => a.name.localeCompare(b.name, undefined, { sensitivity: 'base' });

/**
 * Settings › Connections (ADR 0031): what this workspace is connected to, on a board by role, and one connection's page
 * at #/settings/mcps/{id}. APIs added before ADR 0030 show among the tools and open at #/settings/integrations/{id}.
 */
export function McpsSection() {
  const t = useT();
  const serverId = useMcpServerId();
  const [state, setState] = useState<ListState>({ status: 'loading' });
  const [adding, setAdding] = useState(false);
  const [notice, setNotice] = useState<Notice>(null);

  const load = useCallback(async () => {
    setState({ status: 'loading' });
    try {
      // APIs show only when there are any; the board still works when they can't be read.
      const [servers, apis] = await Promise.all([api.mcps(), api.integrations().catch(() => [] as Integration[])]);
      setState({ status: 'ready', servers: servers.sort(byName), apis });
    } catch {
      setState({ status: 'error' });
    }
  }, []);

  useEffect(() => { void load(); }, [load, serverId]);

  const servers = state.status === 'ready' ? state.servers : [];
  const apis = state.status === 'ready' ? state.apis : [];

  if (serverId) {
    return (
      <McpServerPage serverId={serverId}
        onRemoved={(server) => { setNotice({ kind: 'removed', name: server.name }); window.location.hash = settingsHref('mcps'); }} />
    );
  }

  function added(server: McpServer) {
    setAdding(false);
    setState({ status: 'ready', apis, servers: [...servers.filter((other) => other.id !== server.id), server].sort(byName) });
    setNotice({ kind: 'added', name: server.name });
  }

  const changed = (server: McpServer) => {
    setNotice(null);
    setState({ status: 'ready', apis, servers: servers.map((other) => (other.id === server.id ? server : other)) });
  };
  const connections: Connection[] = [
    ...servers.map((server) => ({ server, api: false, summary: summary(server, t), href: mcpHref(server.id) })),
    ...apis.map((integration) => ({ server: asToolServer(integration), api: true, summary: apiSummary(integration, t),
      href: integrationHref(integration.id) })),
  ].sort((a, b) => byName(a.server, b.server));

  const add = (
    <button type="button" className="btn primary sm" onClick={() => { setNotice(null); setAdding(true); }}>
      <Icon name="plus" size={16} /> {t('mcp.add')}
    </button>
  );

  return (
    <SettingsCard id="settings-mcps" title={t('settings.mcps')} lead={t('mcp.lead')}
      action={state.status === 'ready' && connections.length > 0 && add}>
      <p className="save-status" role="status">
        {notice && (
          <>
            <Icon name="check" size={16} /> {t(notice.kind === 'added' ? 'mcp.added' : 'mcp.removed', { name: notice.name })}
            {notice.kind === 'added' && <> <a href={AGENTS_HREF}>{t('mcp.useInAgent')}</a></>}
          </>
        )}
      </p>
      {state.status === 'loading' && <LoadingState />}
      {state.status === 'error' && <ErrorState onRetry={() => void load()} />}
      {state.status === 'ready' && connections.length === 0 && (
        <div className="topics-empty">
          <h3>{t('mcp.empty.title')}</h3>
          <p>{t('mcp.empty.body')}</p>
          <p className="mcp-empty-add">{add}</p>
        </div>
      )}
      {connections.length > 0 && <ConnectionsBoard connections={connections} onChanged={changed} />}
      {adding && <AddMcpDialog onClose={() => setAdding(false)} onAdded={added} />}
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
