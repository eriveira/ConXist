import { useCallback, useEffect, useState } from 'react';
import { api } from '../../api/client';
import { Icon } from '../../components/Icon';
import { allowedTools, type McpCheck, type McpServer, type McpTool } from '../../domain/mcps';
import { dateTime } from '../../domain/time';
import { useLanguage, useT } from '../../i18n/i18n';
import { problemMessage } from '../../i18n/problems';
import { settingsHref } from '../../navigation';
import { ErrorState, LoadingState, SavedStatus } from '../../components/SettingsParts';
import { AddMcpDialog } from './AddMcpDialog';
import { LogoBox } from '../../components/LogoBox';
import { McpLogo, McpStatusPill, McpToolTable } from '../../components/McpParts';
import { RemoveMcpDialog } from './RemoveMcpDialog';

type PageState = { status: 'loading' } | { status: 'error' } | { status: 'gone' } | { status: 'ready'; server: McpServer };
type Check = { state: 'idle' } | { state: 'checking' } | { state: 'done'; check: McpCheck } | { state: 'error' };

/**
 * One MCP server: how it answers, its tools with the ones agents may use (each tick saves at once), and what can be
 * done with it: check it now, sign in again or replace its token, remove it.
 */
export function McpServerPage({ serverId, onRemoved }: { serverId: string; onRemoved: (server: McpServer) => void }) {
  const t = useT();
  const language = useLanguage();
  const [state, setState] = useState<PageState>({ status: 'loading' });
  const [check, setCheck] = useState<Check>({ state: 'idle' });
  const [saving, setSaving] = useState<string | null>(null);
  const [saved, setSaved] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);
  const [dialog, setDialog] = useState<'signIn' | 'remove' | null>(null);

  const load = useCallback(async () => {
    setState({ status: 'loading' });
    try {
      setState({ status: 'ready', server: await api.mcp(serverId) });
    } catch (error) {
      setState(error instanceof Error && 'status' in error && error.status === 404 ? { status: 'gone' } : { status: 'error' });
    }
  }, [serverId]);

  useEffect(() => { void load(); }, [load]);

  const back = <a className="back" href={settingsHref('mcps')}><Icon name="back" size={16} /> {t('mcp.back')}</a>;
  if (state.status === 'loading') return <section className="settings-card">{back}<LoadingState /></section>;
  if (state.status === 'error') return <section className="settings-card">{back}<ErrorState onRetry={() => void load()} /></section>;
  if (state.status === 'gone') {
    return <section className="settings-card">{back}<p className="alert error" role="alert"><Icon name="alert" /> {t('mcp.notFound')}</p></section>;
  }
  const { server } = state;
  const allowed = new Set(allowedTools(server).map((tool) => tool.name));

  async function toggle(tool: McpTool) {
    await save([tool.name], !allowed.has(tool.name), tool.name);
  }

  /** Saves the tools whose tick changes in one call; `saving` names the tool, or the group, being saved. */
  async function save(names: readonly string[], allow: boolean, what: string) {
    const next = new Set(allowed);
    names.forEach((name) => (allow ? next.add(name) : next.delete(name)));
    setSaving(what);
    setSaved(false);
    setProblem(null);
    try {
      setState({ status: 'ready', server: await api.updateMcp(server.id, server.name, [...next]) });
      setSaved(true);
    } catch (error) {
      setProblem(problemMessage(error, t));
    } finally {
      setSaving(null);
    }
  }

  async function runCheck() {
    setCheck({ state: 'checking' });
    try {
      const result = await api.checkMcp(server.id);
      setState({ status: 'ready', server: result.server });
      setCheck({ state: 'done', check: result });
    } catch {
      setCheck({ state: 'error' });
    }
  }

  const titleId = `mcp-${server.id}`;
  return (
    <section className="settings-card" aria-labelledby={titleId}>
      {back}
      <div className="mcp-head">
        <McpLogo name={server.name} icon={server.icon} />
        <h2 id={titleId}>{server.name} <McpStatusPill status={server.status} /></h2>
      </div>
      <p className="lead mcp-address">
        {t('mcp.page.meta', { address: server.address, auth: t(`mcp.auth.${server.auth}`), checked: dateTime(server.checkedAt, language) })}
      </p>
      {server.status !== 'WORKS' && (
        <p className="alert info"><Icon name="alert" /> {t(`mcp.state.${server.status}`)}</p>
      )}
      <div className="vendor-actions mcp-actions">
        <button type="button" className="btn sm" disabled={check.state === 'checking'} onClick={() => void runCheck()}>
          {check.state === 'checking' ? t('mcp.page.checking') : t('mcp.page.check')}
        </button>
        {server.auth !== 'NONE' && (
          <button type="button" className={server.status === 'SIGN_IN_NEEDED' ? 'btn sm primary' : 'btn sm'}
            onClick={() => setDialog('signIn')}>
            {t(server.auth === 'TOKEN' ? 'mcp.page.replaceToken' : 'mcp.page.signInAgain')}
          </button>
        )}
        <button type="button" className="btn sm danger" onClick={() => setDialog('remove')}>{t('mcp.page.remove')}</button>
      </div>
      <CheckResult check={check} />
      <LogoBox key={server.logo?.fetchedAt ?? ''} target={server}
        onAddress={async (address) => setState({ status: 'ready', server: await api.useMcpLogo(server.id, address) })}
        onUpload={async (image) => setState({ status: 'ready', server: await api.uploadMcpLogo(server.id, image) })}
        onDrop={async () => setState({ status: 'ready', server: await api.dropMcpLogo(server.id) })} />
      <div className="models-head">
        <h3>{t('mcp.page.tools')}</h3>
        <span className="muted">{t('mcp.page.toolsCount', { total: server.tools.length, count: allowed.size })}</span>
        <SavedStatus saved={saved} />
      </div>
      {problem && <p className="alert error" role="alert"><Icon name="alert" /> {problem}</p>}
      {/* A connection that reads a code host through it (ADR 0065) shows its own tools, then the host's. */}
      {toolGroups(server).map((group) => (
        <section key={group.name} className="mcp-tool-group" aria-label={group.label ? group.name : undefined}>
          {group.label && <h4>{group.name}</h4>}
          <McpToolTable server={server} tools={group.tools} allowed={allowed} busy={saving}
            fresh={check.state === 'done' ? new Set(check.check.newTools) : undefined} onToggle={(tool) => void toggle(tool)}
            onMany={(names, allow) => void save(names, allow, `*${group.name}`)} />
        </section>
      ))}
      {dialog === 'signIn' && (
        <AddMcpDialog server={server} onClose={() => setDialog(null)}
          onAdded={(next) => { setDialog(null); setCheck({ state: 'idle' }); setState({ status: 'ready', server: next }); }} />
      )}
      {dialog === 'remove' && (
        <RemoveMcpDialog server={server} onClose={() => setDialog(null)} onRemoved={() => { setDialog(null); onRemoved(server); }} />
      )}
    </section>
  );
}

/** How Check now went, read out once it arrives. */
function CheckResult({ check }: { check: Check }) {
  const t = useT();
  let text = '';
  let failed = false;
  if (check.state === 'error') {
    text = t('mcp.check.unreachable');
    failed = true;
  } else if (check.state === 'done' && check.check.works) {
    const fresh = check.check.newTools;
    text = fresh.length ? t('mcp.check.new', { count: fresh.length, names: fresh.join(', ') }) : t('mcp.check.works');
  } else if (check.state === 'done') {
    const known = ['sign-in-needed', 'not-mcp', 'unreachable'];
    const code = known.includes(check.check.error ?? '') ? check.check.error : 'unreachable';
    text = t(`mcp.check.${code}` as 'mcp.check.unreachable');
    failed = true;
  }
  return <p className={failed ? 'status-line failed' : 'status-line'} role="status">{text}</p>;
}

/** Its tools in one group, or, when it reads a code host through it, its own and then the host's, each named. */
function toolGroups(server: McpServer): { name: string; label: boolean; tools: McpServer['tools'] }[] {
  const through = server.through;
  if (!through || through.tools.length === 0) return [{ name: server.name, label: false, tools: server.tools }];
  const host = new Set(through.tools);
  return [
    { name: server.name, label: true, tools: server.tools.filter((tool) => !host.has(tool.name)) },
    { name: through.name, label: true, tools: server.tools.filter((tool) => host.has(tool.name)) },
  ].filter((group) => group.tools.length > 0);
}
