import { type ReactNode, useCallback, useEffect, useId, useRef, useState } from 'react';
import { api } from '../../api/client';
import { Icon } from '../../components/Icon';
import { Pill } from '../../components/Pill';
import { Switch } from '../../components/Switch';
import type { AgentToolUse, ConxistToolSwitch } from '../../domain/agents';
import type { AgentStorageSettings, AgentStorageTool, StorageConnection, StorageToolId } from '../../domain/storage';
import { toolDescription, toolLabel, useLanguage, useT } from '../../i18n/i18n';
import type { MessageKey } from '../../i18n/messages';
import { problemMessage } from '../../i18n/problems';
import { agentHref, settingsHref, STORAGE_SETTINGS_HREF } from '../../navigation';
import { ErrorState, LoadingState, SavedStatus, SettingsCard } from './SettingsParts';

type Storage = { connection: StorageConnection; tools: AgentStorageTool[] } | null | 'error';
type Ready = { status: 'ready'; switches: ConxistToolSwitch[]; uses: AgentToolUse[]; storage: Storage };
type State = { status: 'loading' } | { status: 'error' } | Ready;

/** What a press asks before or instead of saving: a tool an agent uses stays on, a tool that changes files asks first. */
type Hold = { tool: string; kind: 'in-use' | 'ask' | 'ask-tuga' } | null;

/**
 * Every tool ConXist itself gives agents and Tuga, in one place (ADR 0038), each with a switch for agents and one for
 * Tuga (ADR 0040). A tool an agent uses stays on for agents; a storage tool that changes files asks before agents or
 * Tuga get it. Tuga only proposes such a change in the chat, in the folders a person lets it write in (ADR 0041).
 */
export function ConxistToolsSection() {
  const t = useT();
  const [state, setState] = useState<State>({ status: 'loading' });
  const [busy, setBusy] = useState<string | null>(null);
  const [saved, setSaved] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);
  const [hold, setHold] = useState<Hold>(null);

  const load = useCallback(async () => {
    setState({ status: 'loading' });
    try {
      const [switches, uses, storage] = await Promise.all([api.conxistToolSwitches(), api.agentToolUses(), readStorage()]);
      setState({ status: 'ready', switches, uses, storage });
    } catch {
      setState({ status: 'error' });
    }
  }, []);
  useEffect(() => { void load(); }, [load]);

  async function change(ready: Ready, key: string, step: () => Promise<Partial<Ready>>) {
    if (busy) return;
    setBusy(key);
    setSaved(false);
    setProblem(null);
    setHold(null);
    try {
      const next = await step();
      setState({ ...ready, ...next });
      setSaved(true);
    } catch (error) {
      setProblem(problemMessage(error, t));
    } finally {
      setBusy(null);
    }
  }

  return (
    <SettingsCard id="settings-tools" title={t('settings.tools')}
      lead={<>{t('settings.tools.lead')} <a href={settingsHref('mcps')}>{t('settings.mcps')}</a>.</>}>
      {state.status === 'loading' && <LoadingState />}
      {state.status === 'error' && <ErrorState onRetry={() => void load()} />}
      {state.status === 'ready' && (
        <>
          <div className="cx-tools-status"><SavedStatus saved={saved && !busy} /></div>
          {problem && <p className="alert error" role="alert"><Icon name="alert" /> {problem}</p>}
          <MeetingTools switches={state.switches} uses={state.uses} busy={busy} hold={hold} onHold={setHold}
            onSet={(tool, agents, tuga) => change(state, tool, async () =>
              ({ switches: await api.setConxistToolSwitch(tool, agents, tuga) }))} />
          <StorageTools storage={state.storage} busy={busy} hold={hold} onHold={setHold} onRetry={() => void load()}
            onSet={(key, step) => change(state, key, async () => {
              const settings = await step();
              return state.storage && state.storage !== 'error'
                ? { storage: { connection: state.storage.connection, tools: settings.tools } } : {};
            })} />
          <p className="note"><Icon name="info" size={14} />
            <span>{t('settings.tools.report')} <a href={settingsHref('guardrails')}>{t('settings.guardrails')}</a>.</span>
          </p>
        </>
      )}
    </SettingsCard>
  );
}

/** The storage half fails on its own, so the meeting tools still show. */
async function readStorage(): Promise<Storage> {
  try {
    const connection = await api.storage();
    return connection ? { connection, tools: (await api.agentStorage()).tools } : null;
  } catch {
    return 'error';
  }
}

function MeetingTools({ switches, uses, busy, hold, onHold, onSet }: {
  switches: ConxistToolSwitch[]; uses: AgentToolUse[]; busy: string | null; hold: Hold; onHold: (hold: Hold) => void;
  onSet: (tool: string, agents: boolean, tuga: boolean) => Promise<void>;
}) {
  const t = useT();
  const heading = useId();
  return (
    <section className="cx-tools" aria-labelledby={heading}>
      <div className="cx-tools-h">
        <h3 id={heading}>{t('settings.tools.meetings')}</h3>
        <small>{t('settings.tools.meetings.lead')}</small>
      </div>
      <ul>
        {switches.map((each) => {
          const users = uses.filter((use) => use.tool === each.tool);
          return (
            <MeetingTool key={each.tool} tool={each} uses={users} busy={busy} held={hold?.tool === each.tool}
              onAgents={(on) => {
                if (!on && users.length > 0) onHold({ tool: each.tool, kind: 'in-use' });
                else void onSet(each.tool, on, each.tuga);
              }}
              onTuga={(on) => void onSet(each.tool, each.agents, on)} />
          );
        })}
      </ul>
    </section>
  );
}

function MeetingTool({ tool, uses, busy, held, onAgents, onTuga }: {
  tool: ConxistToolSwitch; uses: AgentToolUse[]; busy: string | null; held: boolean;
  onAgents: (on: boolean) => void; onTuga: (on: boolean) => void;
}) {
  const t = useT();
  const [open, setOpen] = useState(false);
  const details = useId();
  const name = toolLabel(t, tool.tool);
  const where = (use: AgentToolUse) => [t(`settings.tools.where.${use.where}` as MessageKey),
    ...(use.archived ? [t('settings.tools.archived')] : [])].join(', ');
  const tuga = <a className="cx-tool-user cx-tool-tuga" href={settingsHref('tuga')}>Tuga</a>;
  const agentLinks = uses.map((use) => (
    <a key={use.agentId} className="cx-tool-user" href={agentHref(use.agentId)}>{use.agentName}</a>
  ));
  return (
    <li className="cx-tool" aria-busy={busy === tool.tool || undefined}>
      <div className="cx-tool-h">
        <b>{name}</b> <code>{shortName(tool.toolName)}</code>
        <Kind readOnly={tool.readOnly} changes={t('settings.tools.changesThings')} />
        <ToolSwitches name={name} agents={tool.agents} tuga={tool.tuga} busy={busy !== null}
          onAgents={onAgents} onTuga={onTuga} />
      </div>
      <small>{toolDescription(t, tool.tool)}</small>
      <div className="cx-tool-users">
        <UsedBy count={uses.length + (tool.tuga ? 1 : 0)} />
        {agentLinks}
        {tool.tuga && tuga}
        <button type="button" className="link disclosure" aria-expanded={open} aria-controls={details}
          aria-label={t('settings.tools.details.of', { name })} onClick={() => setOpen(!open)}>
          <Icon name={open ? 'down' : 'chevron'} size={14} /> {t('settings.tools.details')}
        </button>
      </div>
      {held && <InUse names={uses.map((use) => use.agentName)} links={agentLinks} />}
      <div id={details} className="cx-tool-details" hidden={!open}>
        <dl>
          <dt>{t('settings.tools.modelName')}</dt><dd><code>{tool.toolName}</code></dd>
          <dt>{t('settings.tools.inputs')}</dt><dd>{t(`settings.tools.inputs.${tool.tool}` as MessageKey)}</dd>
          <dt>{t('settings.tools.limits')}</dt>
          <dd>{t('settings.tools.limits.body')} <a href={settingsHref('general')}>{t('settings.general')}</a></dd>
          <dt>{t('settings.tools.reads')}</dt><dd>{t('settings.tools.reads.body')}</dd>
          <dt>{t('settings.tools.usedBy')}</dt>
          <dd>
            {uses.length === 0 && !tool.tuga ? t('settings.tools.nobody') : (
              <ul className="cx-tool-where">
                {uses.map((use) => (
                  <li key={use.agentId}><a href={agentHref(use.agentId)}>{use.agentName}</a> <small>{where(use)}</small></li>
                ))}
                {tool.tuga && <li>{tuga} <small>{t('settings.tools.tuga')}</small></li>}
              </ul>
            )}
          </dd>
        </dl>
        <p className="note"><Icon name="info" size={14} /> {t('settings.tools.data')}</p>
      </div>
    </li>
  );
}

function StorageTools({ storage, busy, hold, onHold, onRetry, onSet }: {
  storage: Storage; busy: string | null; hold: Hold; onHold: (hold: Hold) => void; onRetry: () => void;
  onSet: (key: string, step: () => Promise<AgentStorageSettings>) => Promise<void>;
}) {
  const t = useT();
  const heading = useId();
  if (storage === 'error') {
    return (
      <section className="cx-tools" aria-labelledby={heading}>
        <div className="cx-tools-h"><h3 id={heading}>{t('settings.tools.storage')}</h3></div>
        <p className="alert error" role="alert">
          <Icon name="alert" /> <span className="grow">{t('settings.tools.storage.error')}</span>
          <button type="button" className="link" onClick={onRetry}>{t('settings.retry')}</button>
        </p>
      </section>
    );
  }
  if (!storage) {
    return (
      <section className="cx-tools" aria-labelledby={heading}>
        <div className="cx-tools-h"><h3 id={heading}>{t('settings.tools.storage')}</h3></div>
        <div className="cx-tools-empty">
          <b>{t('settings.tools.storage.none.title')}</b>
          <span>{t('settings.tools.storage.none.body')}</span>
          <a className="btn sm" href={settingsHref('mcps')}>{t('settings.tools.storage.connect')}</a>
        </div>
      </section>
    );
  }
  const ids = (pick: (tool: AgentStorageTool) => boolean, tool: StorageToolId, on: boolean) => storage.tools
    .filter((each) => (each.tool === tool ? on : pick(each))).map((each) => each.tool);
  const setAgents = (tool: StorageToolId, on: boolean) =>
    onSet(tool, () => api.setAgentStorageTools(ids((each) => each.allowed, tool, on)));
  const setTuga = (tool: StorageToolId, on: boolean) =>
    onSet(tool, () => api.setTugaStorageTools(ids((each) => each.tuga, tool, on)));
  return (
    <section className="cx-tools" aria-labelledby={heading}>
      <div className="cx-tools-h">
        <h3 id={heading}>{t('settings.tools.storage.named', { name: storage.connection.name, place: storage.connection.place })}</h3>
        <small>{t('settings.tools.storage.lead')} <a href={STORAGE_SETTINGS_HREF}>{t('settings.tools.storage.link')}</a>.</small>
      </div>
      <ul>
        {storage.tools.map((tool) => {
          const name = t(`storage.tool.${tool.tool}` as MessageKey);
          const users = Array.from(new Set(tool.usedBy));
          const held = hold?.tool === tool.tool ? hold.kind : null;
          return (
            <li key={tool.tool} className="cx-tool" aria-busy={busy === tool.tool || undefined}>
              <div className="cx-tool-h">
                <b>{name}</b> <code>{tool.tool}</code>
                <Kind readOnly={!tool.changesThings} changes={t('settings.tools.changesFiles')} />
                <ToolSwitches name={name} agents={tool.allowed} tuga={tool.tuga}
                  busy={busy !== null}
                  onAgents={(on) => {
                    if (!on && users.length > 0) onHold({ tool: tool.tool, kind: 'in-use' });
                    else if (on && tool.changesThings) onHold({ tool: tool.tool, kind: 'ask' });
                    else void setAgents(tool.tool, on);
                  }}
                  onTuga={(on) => {
                    if (on && tool.changesThings) onHold({ tool: tool.tool, kind: 'ask-tuga' });
                    else void setTuga(tool.tool, on);
                  }} />
              </div>
              <small>{t(`storage.tool.${tool.tool}.about` as MessageKey)}</small>
              {tool.changesThings && (
                <small className="muted">{t('settings.tools.tugaAsks')}{' '}
                  <a href={STORAGE_SETTINGS_HREF}>{t('settings.tools.tugaFolders')}</a>.</small>
              )}
              <div className="cx-tool-users">
                <UsedBy count={users.length + (tool.tuga ? 1 : 0)} />
                {users.map((user) => <span key={user} className="cx-tool-name">{user}</span>)}
                {tool.tuga && <a className="cx-tool-user cx-tool-tuga" href={settingsHref('tuga')}>Tuga</a>}
              </div>
              {held === 'in-use' && <InUse names={users} links={null} />}
              {(held === 'ask' || held === 'ask-tuga') && (
                <AskFirst name={name} place={storage.connection.place} forTuga={held === 'ask-tuga'}
                  onAnswer={(allow, from) => {
                    // The question goes away with the focus in it, so focus goes back to the switch that asked.
                    const switches = from.closest('li')?.querySelectorAll<HTMLButtonElement>('[role="switch"]');
                    const back = switches?.[held === 'ask-tuga' ? 1 : 0];
                    onHold(null);
                    requestAnimationFrame(() => back?.focus());
                    if (allow && held === 'ask-tuga') void setTuga(tool.tool, true);
                    else if (allow) void setAgents(tool.tool, true);
                  }} />
              )}
            </li>
          );
        })}
      </ul>
    </section>
  );
}

/** The two switches of one tool: may agents pick it, may Tuga use it. */
function ToolSwitches({ name, agents, tuga, busy, onAgents, onTuga }: {
  name: string; agents: boolean; tuga: boolean; busy: boolean;
  onAgents: (on: boolean) => void; onTuga: (on: boolean) => void;
}) {
  const t = useT();
  return (
    <span className="cx-tool-switches">
      <Switch on={agents} name={t('settings.tools.agents')} label={t('settings.tools.agents.label', { name })}
        onLabel={t('settings.tools.on')} offLabel={t('settings.tools.off')}
        onChange={(on) => { if (!busy) onAgents(on); }} />
      <Switch on={tuga} name="Tuga" label={t('settings.tools.tuga.label', { name })}
        onLabel={t('settings.tools.on')} offLabel={t('settings.tools.off')}
        onChange={(on) => { if (!busy) onTuga(on); }} />
    </span>
  );
}

function UsedBy({ count }: { count: number }) {
  const t = useT();
  return <span className="muted">{t(count === 0 ? 'settings.tools.nobody' : 'settings.tools.usedBy')}</span>;
}

/** Why a tool an agent uses stays on for agents, naming those agents (ADR 0040). */
function InUse({ names, links }: { names: string[]; links: ReactNode }) {
  const t = useT();
  const list = new Intl.ListFormat(useLanguage(), { type: 'conjunction' }).format(names);
  return (
    <p className="alert info cx-tool-lock" role="status">
      <Icon name="lock" size={16} />
      <span>
        {t(names.length > 1 ? 'settings.tools.inUse.many' : 'settings.tools.inUse.one', { names: list })}
        {links && <span className="cx-tool-users">{links}</span>}
      </span>
    </p>
  );
}

/**
 * Asks before agents may use a storage tool that changes files, as Connections does (ADR 0022), or before Tuga may
 * propose such changes in the chat (ADR 0041).
 */
function AskFirst({ name, place, forTuga, onAnswer }: {
  name: string; place: string; forTuga: boolean; onAnswer: (allow: boolean, from: HTMLElement) => void;
}) {
  const t = useT();
  const id = useId();
  const ref = useRef<HTMLDivElement>(null);
  useEffect(() => { ref.current?.focus(); }, []);
  const answer = (allow: boolean) => { if (ref.current) onAnswer(allow, ref.current); };
  return (
    <div ref={ref} className="tool-ask" role="group" tabIndex={-1} aria-labelledby={`${id}-ask`} data-own-escape
      aria-describedby={`${id}-ask-body`}
      onKeyDown={(event) => { if (event.key === 'Escape') { event.preventDefault(); answer(false); } }}>
      <b id={`${id}-ask`}>{forTuga ? t('settings.tools.tugaWarn.title') : t('mcp.warn.title', { name })}</b>
      <span id={`${id}-ask-body`}>
        <span className="tool-ask-text">{t(forTuga ? 'settings.tools.tugaWarn.body' : 'storage.warn.body')}</span>
        <span className="tool-ask-text warn"><Icon name="alert" size={14} /> {t('storage.warn.undo', { place })}</span>
      </span>
      <span className="tool-ask-actions">
        <button type="button" className="btn sm" onClick={() => answer(false)}>{t('mcp.warn.keep')}</button>
        <button type="button" className="btn sm primary" onClick={() => answer(true)}>
          {t(forTuga ? 'settings.tools.tugaWarn.allow' : 'mcp.warn.allow')}
        </button>
      </span>
    </div>
  );
}

function Kind({ readOnly, changes }: { readOnly: boolean; changes: string }) {
  const t = useT();
  return readOnly ? <Pill tone="live">{t('settings.tools.readsOnly')}</Pill> : <Pill tone="preview">{changes}</Pill>;
}

/** The name after the dot, as people see it in a run: {@code get_transcript}. */
function shortName(toolName: string): string {
  return toolName.slice(toolName.indexOf('.') + 1);
}
