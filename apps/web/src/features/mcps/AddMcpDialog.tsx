import { type FormEvent, useEffect, useId, useRef, useState } from 'react';
import { ApiError, api } from '../../api/client';
import { Dialog } from '../../components/Dialog';
import { Icon } from '../../components/Icon';
import { Stepper } from '../../components/Stepper';
import {
  addressProblem, hostOf, MAX_MCP_NAME, type McpConnection, type McpServer, type McpTool, readTools,
  type SupportedServer,
} from '../../domain/mcps';
import { useT } from '../../i18n/i18n';
import { knownText, problemMessage, problemText } from '../../i18n/problems';
import { GITHUB_VIEW, GitHubTokenSteps } from './GitHubTokenSteps';
import { McpLogo, McpToolTable } from '../../components/McpParts';
import { McpPickList } from './McpPickList';

/** How often the dialog asks whether the person finished on the server's sign-in page. */
export const MCP_SIGN_IN_POLL_MS = 1_500;
/** After this many failed asks in a row the dialog stops and says so. */
const MAX_POLL_FAILURES = 5;

type Step =
  | { kind: 'pick' }
  | { kind: 'address' }
  | { kind: 'checking' }
  | { kind: 'failed' }
  | { kind: 'signIn'; connection: McpConnection; waiting: boolean }
  | { kind: 'token'; asked: boolean; connection: McpConnection | null }
  | { kind: 'tools'; connection: McpConnection };

/**
 * Adds an MCP server from the list ConXist supports (ADR 0030), or signs an added one in again ({@code server}).
 * ConXist knows each listed server's address and finds how to sign in: the server's own sign-in page in a new window,
 * a token, or nothing. Then the person ticks the read tools agents may use; they come ticked. Adding any server by its
 * address is on hold: the list offers it only when the API allows it.
 */
export function AddMcpDialog({ server, onClose, onAdded, onStorage }: {
  server?: McpServer; onClose: () => void; onAdded: (server: McpServer) => void;
  /** Opens Cloudflare R2's own dialog, picked from the same list (ADR 0033). */
  onStorage?: () => void;
}) {
  const t = useT();
  const [address, setAddress] = useState(server?.address ?? '');
  const [token, setToken] = useState('');
  const [name, setName] = useState('');
  const [allowed, setAllowed] = useState<Set<string>>(new Set());
  const [step, setStep] = useState<Step>(server ? { kind: 'checking' } : { kind: 'pick' });
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const started = useRef(false);
  const ids = { address: useId(), token: useId(), name: useId(), help: useId(), error: useId() };
  const [listed, setListedState] = useState<SupportedServer | null>(null);
  // Read when a connection is ready, which may be in the same turn as the pick.
  const picked = useRef<SupportedServer | null>(null);
  function setListed(supported: SupportedServer | null) {
    picked.current = supported;
    setListedState(supported);
  }
  const github = (listed?.id ?? server?.view) === GITHUB_VIEW;
  // A server from the list goes by its name; one added by its address, by its host.
  const host = listed?.name ?? server?.name ?? hostOf(server?.address ?? address.trim());

  async function ready(connection: McpConnection) {
    if (server) {
      setStep({ kind: 'checking' });
      try {
        onAdded(await api.mcpSignedIn(server.id, connection.id));
      } catch (problem) {
        setError(problemMessage(problem, t));
        setStep({ kind: 'failed' });
      }
      return;
    }
    // A server from the list goes by the service's name; one read through a connection keeps that one's (ADR 0065).
    const from = picked.current;
    setName((from?.sameService?.name ?? from?.name ?? connection.suggestedName ?? host).slice(0, MAX_MCP_NAME));
    setAllowed(new Set(readTools(connection.tools).map((tool) => tool.name)));
    setStep({ kind: 'tools', connection });
  }

  function answered(connection: McpConnection, back: Step) {
    if (connection.status === 'READY') void ready(connection);
    else if (connection.status === 'SIGNING_IN') setStep({ kind: 'signIn', connection, waiting: false });
    else if (connection.status === 'TOKEN_NEEDED') setStep({ kind: 'token', asked: true, connection });
    else {
      setError(t('mcp.signIn.failed'));
      setStep(back);
    }
  }

  async function connect(withToken: string | null, back: Step, to: string = address) {
    setBusy(true);
    setError(null);
    setStep({ kind: 'checking' });
    try {
      // A code host read through a connection the workspace has (ADR 0065): that connection, at the host's address.
      const through = !server && picked.current?.sameService ? picked.current.sameService.id : null;
      const start = server ? { serverId: server.id }
        : through ? { serverId: through, address: to.trim() } : { address: to.trim() };
      answered(await api.startMcpConnection(withToken ? { ...start, token: withToken } : start), back);
    } catch (problem) {
      setError(problemMessage(problem, t));
      setStep(back);
    } finally {
      setBusy(false);
    }
  }

  function pick(supported: SupportedServer) {
    setAddress(supported.address);
    setListed(supported);
    void connect(null, { kind: 'pick' }, supported.address);
  }

  // Signing an added server in again starts at once: its address is known.
  useEffect(() => {
    if (server && !started.current) {
      started.current = true;
      void connect(null, { kind: 'failed' });
    }
  });

  const waitingFor = step.kind === 'signIn' && step.waiting ? step.connection.id : null;
  useEffect(() => {
    if (!waitingFor) return undefined;
    let stopped = false;
    let failures = 0;
    const timer = window.setInterval(() => {
      void api.mcpConnection(waitingFor).then((connection) => {
        failures = 0;
        if (stopped || connection.status === 'SIGNING_IN') return;
        stopped = true;
        window.clearInterval(timer);
        if (connection.status === 'FAILED') {
          setError(problemText(`mcp.${connection.error ?? 'sign-in-refused'}`, t));
          setStep((current) => current.kind === 'signIn' ? { ...current, waiting: false } : current);
          return;
        }
        void ready(connection);
      }).catch((problem: unknown) => {
        if (stopped) return;
        failures += 1;
        const gone = problem instanceof ApiError && problem.status >= 400 && problem.status < 500;
        if (gone || failures >= MAX_POLL_FAILURES) {
          stopped = true;
          window.clearInterval(timer);
          setError(problemMessage(problem, t));
          setStep(server ? { kind: 'failed' } : { kind: 'pick' });
        }
      });
    }, MCP_SIGN_IN_POLL_MS);
    return () => {
      stopped = true;
      window.clearInterval(timer);
    };
  }, [waitingFor]);

  function openSignIn(connection: McpConnection) {
    if (!connection.signInUrl) return;
    setError(null);
    // Opened inside the click so the browser allows it. The page it opens can't reach back into ConXist.
    const opened = window.open(connection.signInUrl, 'mcp-sign-in', 'popup,width=520,height=720');
    if (opened) opened.opener = null;
    setStep({ kind: 'signIn', connection, waiting: true });
  }

  async function submitAddress(event: FormEvent) {
    event.preventDefault();
    const problem = addressProblem(address);
    if (problem) {
      setError(t(problem === 'empty' ? 'mcp.address.empty' : 'mcp.address.invalid'));
      return;
    }
    await connect(null, { kind: 'address' });
  }

  async function submitToken(event: FormEvent, current: Extract<Step, { kind: 'token' }>) {
    event.preventDefault();
    if (token.trim() === '') return;
    await connect(token.trim(), current);
  }

  async function finish(connection: McpConnection) {
    setBusy(true);
    setError(null);
    try {
      onAdded(await (connection.serverId
        ? api.addMcpRepository(connection.serverId, connection.id, [...allowed])
        : api.addMcp(connection.id, name.trim(), [...allowed])));
    } catch (problem) {
      setError(problemMessage(problem, t));
      setBusy(false);
    }
  }

  function toggle(tool: McpTool) {
    setAllowed((current) => {
      const next = new Set(current);
      if (next.has(tool.name)) next.delete(tool.name);
      else next.add(tool.name);
      return next;
    });
  }

  function setMany(names: string[], allow: boolean) {
    setAllowed((current) => {
      const next = new Set(current);
      names.forEach((name) => (allow ? next.add(name) : next.delete(name)));
      return next;
    });
  }

  const back = !server && (
    <button type="button" className="btn ghost" disabled={busy}
      onClick={() => { setError(null); setStep({ kind: 'pick' }); }}>
      {t('dialog.backStep')}
    </button>
  );
  const alert = error && <p id={ids.error} className="alert error" role="alert"><Icon name="alert" /> {error}</p>;
  // Read through a connection the workspace has (ADR 0065): named for the host and that connection, as nothing is added.
  const throughName = !server && step.kind === 'tools' && step.connection.serverId ? listed?.sameService?.name : undefined;
  const title = server ? t('mcp.dialog.again', { name: server.name })
    : throughName && listed ? t('mcp.dialog.through', { host: listed.name, name: throughName }) : t('mcp.dialog.title');
  const formId = `${ids.address}-form`;
  let body;
  let footer;

  if (step.kind === 'pick') {
    body = (
      <McpPickList alert={alert} onPick={pick} onClose={onClose} onStorage={onStorage}
        onOwn={() => { setError(null); setListed(null); setStep({ kind: 'address' }); }} />
    );
    footer = (
      <>
        <span className="grow" />
        <button type="button" className="btn" onClick={onClose}>{t('dialog.cancel')}</button>
      </>
    );
  } else if (step.kind === 'address') {
    body = (
      <form id={formId} className="m-body" onSubmit={(event) => void submitAddress(event)} noValidate>
        <h3>{t('mcp.dialog.title')}</h3>
        <div className="field">
          <label htmlFor={ids.address}>{t('mcp.address.label')}</label>
          <input id={ids.address} className="input" type="text" inputMode="url" autoComplete="off" spellCheck={false}
            placeholder="https://mcp.example.com/mcp" value={address} maxLength={2000}
            aria-invalid={error ? true : undefined} aria-describedby={error ? `${ids.help} ${ids.error}` : ids.help}
            onChange={(event) => { setAddress(event.target.value); setError(null); }} />
          <small id={ids.help} className="hint">{t('mcp.address.help')}</small>
          {alert}
        </div>
      </form>
    );
    footer = (
      <>
        <span className="grow" />
        <button type="button" className="btn" onClick={onClose}>{t('dialog.cancel')}</button>
        <button type="submit" form={formId} className="btn primary">{t('mcp.next')}</button>
      </>
    );
  } else if (step.kind === 'checking') {
    body = (
      <div className="m-body">
        <h3>{title}</h3>
        <p className="mcp-wait" role="status"><Icon name="sync" /> {t('mcp.checking', { host })}</p>
      </div>
    );
    footer = <><span className="grow" /><button type="button" className="btn" disabled>{t('dialog.cancel')}</button></>;
  } else if (step.kind === 'failed') {
    body = <div className="m-body"><h3>{title}</h3>{alert}</div>;
    footer = (
      <>
        <span className="grow" />
        <button type="button" className="btn" onClick={onClose}>{t('dialog.cancel')}</button>
        <button type="button" className="btn primary" onClick={() => void connect(null, { kind: 'failed' })}>{t('settings.retry')}</button>
      </>
    );
  } else if (step.kind === 'signIn') {
    const { connection, waiting } = step;
    body = (
      <div className="m-body">
        <h3>{t('mcp.signIn.title', { host })}</h3>
        {alert}
        {waiting ? (
          <>
            <p className="mcp-wait" role="status"><Icon name="sync" /> {t('mcp.signIn.waiting', { host })}</p>
            <p className="hint">
              {t('mcp.signIn.blocked')}{' '}
              <button type="button" className="link" onClick={() => openSignIn(connection)}>{t('mcp.signIn.reopen')}</button>
            </p>
          </>
        ) : connection.takesTokens && (
          // A server that only signs in (Plaud, Bitbucket: ADR 0061) is never offered a token.
          <button type="button" className="link mcp-switch"
            onClick={() => { setError(null); setStep({ kind: 'token', asked: false, connection }); }}>
            {t('mcp.signIn.useToken')}
          </button>
        )}
      </div>
    );
    footer = (
      <>
        {back}
        <span className="grow" />
        <button type="button" className="btn" onClick={onClose}>{t('dialog.cancel')}</button>
        {!waiting && <button type="button" className="btn primary" onClick={() => openSignIn(connection)}>{t('mcp.signIn.go')}</button>}
      </>
    );
  } else if (step.kind === 'token') {
    const current = step;
    const tokenForm = `${ids.token}-form`;
    body = (
      <form id={tokenForm} className="m-body" onSubmit={(event) => void submitToken(event, current)}>
        <h3>{t('mcp.token.title', { host })}</h3>
        {github ? <GitHubTokenSteps /> : current.asked && <p>{t('mcp.token.help')}</p>}
        <div className="field">
          <label htmlFor={ids.token}>{t('mcp.token.label')}</label>
          <input id={ids.token} className="input" type="password" autoComplete="new-password" data-1p-ignore data-lpignore="true"
            spellCheck={false} value={token} maxLength={8000} disabled={busy}
            aria-invalid={error ? true : undefined}
            aria-describedby={[github ? ids.help : '', error ? ids.error : ''].join(' ').trim() || undefined}
            onChange={(event) => { setToken(event.target.value); setError(null); }} />
          {github && <small id={ids.help} className="hint">{t('mcp.token.github.hint')}</small>}
          {alert}
        </div>
        {current.connection?.status === 'SIGNING_IN' && (
          <button type="button" className="link mcp-switch"
            onClick={() => { setError(null); setStep({ kind: 'signIn', connection: current.connection!, waiting: false }); }}>
            {t('mcp.token.useSignIn')}
          </button>
        )}
      </form>
    );
    footer = (
      <>
        {back}
        <span className="grow" />
        <button type="button" className="btn" onClick={onClose} disabled={busy}>{t('dialog.cancel')}</button>
        <button type="submit" form={tokenForm} className="btn primary" disabled={busy || token.trim() === ''}>
          {busy ? t('mcp.token.connecting') : t('mcp.token.go')}
        </button>
      </>
    );
  } else {
    const { connection } = step;
    const reads = readTools(connection.tools);
    // Read through a connection the workspace has: it keeps its name, and only gains the Repository role (ADR 0065).
    const through = !server && !!connection.serverId;
    const nameOk = through || (name.trim() !== '' && name.trim().length <= MAX_MCP_NAME);
    body = (
      <div className="m-body">
        <div className="mcp-found">
          <McpLogo name={name || host} icon={connection.icon} />
          <h3>{t(connection.tools.length === 1 ? 'mcp.tools.title_one' : 'mcp.tools.title',
            { name: connection.suggestedName ?? host, count: connection.tools.length })}</h3>
        </div>
        {alert}
        {through ? (
          connection.tools.length > 0 && (
            <p className="alert info"><Icon name="check" /> {t('mcp.repository.keeps', { name })}</p>
          )
        ) : (
          <div className="field">
            <label htmlFor={ids.name}>{t('mcp.name.label')}</label>
            <input id={ids.name} className="input" value={name} maxLength={MAX_MCP_NAME} disabled={busy}
              onChange={(event) => { setName(event.target.value); setError(null); }} />
          </div>
        )}
        {connection.tools.length === 0 ? (
          <p className="alert info"><Icon name="info" /> {knownText(`mcp.tools.empty.${listed?.id ?? server?.view}`, 'mcp.tools.empty', t)}</p>
        ) : (
          <>
            <div className="mcp-selrow">
              <span className="hint" aria-live="polite">{t('mcp.tools.ticked', { count: allowed.size, total: connection.tools.length })}</span>
              <span>
                {reads.length > 0 && (
                  <button type="button" className="link" onClick={() => setAllowed(new Set(reads.map((tool) => tool.name)))}>
                    {t('mcp.tools.all')}
                  </button>
                )}
                {reads.length > 0 && ' · '}
                <button type="button" className="link" onClick={() => setAllowed(new Set())}>{t('mcp.tools.none')}</button>
              </span>
            </div>
          </>
        )}
        {connection.tools.length > 0 && (
          <McpToolTable server={{ name }} tools={connection.tools} allowed={allowed} onToggle={toggle} onMany={setMany} />
        )}
      </div>
    );
    footer = (
      <>
        {back}
        {connection.tools.length > 0 && allowed.size === 0 && <span className="hint">{t('mcp.tools.pickOne')}</span>}
        <span className="grow" />
        <button type="button" className="btn" onClick={onClose} disabled={busy}>{t('dialog.cancel')}</button>
        {connection.tools.length === 0 ? (
          <button type="button" className="btn primary" disabled={busy}
            onClick={() => void connect(null, { kind: 'pick' })}>{t('settings.retry')}</button>
        ) : (
          <button type="button" className="btn primary" disabled={busy || allowed.size === 0 || !nameOk}
            onClick={() => void finish(connection)}>
            {busy ? t('mcp.adding') : t(through ? 'mcp.repository.finish' : 'mcp.finish')}
          </button>
        )}
      </>
    );
  }

  const stepIndex = step.kind === 'tools' ? 1 : 0;
  return (
    <Dialog
      title={title}
     
      icon={<Icon name="vendor" />}
      closeLabel={t('dialog.close')}
      onClose={onClose}
      step={step.kind + (step.kind === 'signIn' && step.waiting ? '-waiting' : '')}
      closable={!busy}
      wide={step.kind === 'tools'}
      focusFirst={step.kind === 'address' || step.kind === 'token' ? 'input' : undefined}
      footer={footer}
    >
      {!server && <Stepper steps={[t('mcp.step.connect'), t('mcp.step.tools')]} current={stepIndex} />}
      {body}
    </Dialog>
  );
}
