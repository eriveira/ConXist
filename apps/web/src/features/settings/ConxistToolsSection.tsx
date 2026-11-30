import { useCallback, useEffect, useId, useState } from 'react';
import { api } from '../../api/client';
import { Icon } from '../../components/Icon';
import { Pill } from '../../components/Pill';
import type { AgentToolInfo, AgentToolUse } from '../../domain/agents';
import type { AgentStorageTool, StorageConnection } from '../../domain/storage';
import { toolDescription, toolLabel, useT } from '../../i18n/i18n';
import type { MessageKey } from '../../i18n/messages';
import { agentHref, settingsHref, STORAGE_SETTINGS_HREF } from '../../navigation';
import { ErrorState, LoadingState, SettingsCard } from './SettingsParts';

type Storage = { connection: StorageConnection; tools: AgentStorageTool[] } | null | 'error';
type State =
  | { status: 'loading' } | { status: 'error' }
  | { status: 'ready'; tools: AgentToolInfo[]; uses: AgentToolUse[]; storage: Storage };

/**
 * Every tool ConXist itself gives agents and Tuga, in one place (ADR 0038): the meeting tools, always there, and the
 * storage tools, whose switches stay on the storage card's Agents page. Each says who uses it. Nothing is changed here.
 */
export function ConxistToolsSection() {
  const t = useT();
  const [state, setState] = useState<State>({ status: 'loading' });

  const load = useCallback(async () => {
    setState({ status: 'loading' });
    try {
      const [tools, uses, storage] = await Promise.all([api.agentTools(), api.agentToolUses(), readStorage()]);
      setState({ status: 'ready', tools, uses, storage });
    } catch {
      setState({ status: 'error' });
    }
  }, []);
  useEffect(() => { void load(); }, [load]);

  return (
    <SettingsCard id="settings-tools" title={t('settings.tools')}
      lead={<>{t('settings.tools.lead')} <a href={settingsHref('mcps')}>{t('settings.mcps')}</a>.</>}>
      {state.status === 'loading' && <LoadingState />}
      {state.status === 'error' && <ErrorState onRetry={() => void load()} />}
      {state.status === 'ready' && (
        <>
          <MeetingTools tools={state.tools} uses={state.uses} />
          <StorageTools storage={state.storage} onRetry={() => void load()} />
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

function MeetingTools({ tools, uses }: { tools: AgentToolInfo[]; uses: AgentToolUse[] }) {
  const t = useT();
  const heading = useId();
  return (
    <section className="cx-tools" aria-labelledby={heading}>
      <div className="cx-tools-h">
        <h3 id={heading}>{t('settings.tools.meetings')}</h3>
        <small>{t('settings.tools.meetings.lead')}</small>
      </div>
      <ul>
        {tools.map((tool) => <MeetingTool key={tool.id} tool={tool} uses={uses.filter((use) => use.tool === tool.id)} />)}
      </ul>
    </section>
  );
}

function MeetingTool({ tool, uses }: { tool: AgentToolInfo; uses: AgentToolUse[] }) {
  const t = useT();
  const [open, setOpen] = useState(false);
  const details = useId();
  const name = toolLabel(t, tool.id);
  const where = (use: AgentToolUse) => [t(`settings.tools.where.${use.where}` as MessageKey),
    ...(use.archived ? [t('settings.tools.archived')] : [])].join(', ');
  const tuga = <a className="cx-tool-user cx-tool-tuga" href={settingsHref('tuga')}>Tuga</a>;
  return (
    <li className="cx-tool">
      <div className="cx-tool-h">
        <b>{name}</b> <code>{shortName(tool.toolName)}</code>
        <Kind readOnly={tool.readOnly} changes={t('settings.tools.changesThings')} />
        <span className="cx-tool-state on">{t('settings.tools.always')}</span>
      </div>
      <small>{toolDescription(t, tool.id)}</small>
      <div className="cx-tool-users">
        <span className="muted">{t('settings.tools.usedBy')}</span>
        {uses.map((use) => (
          <a key={use.agentId} className="cx-tool-user" href={agentHref(use.agentId)}>{use.agentName}</a>
        ))}
        {tuga}
        <button type="button" className="link disclosure" aria-expanded={open} aria-controls={details}
          aria-label={t('settings.tools.details.of', { name })} onClick={() => setOpen(!open)}>
          <Icon name={open ? 'down' : 'chevron'} size={14} /> {t('settings.tools.details')}
        </button>
      </div>
      <div id={details} className="cx-tool-details" hidden={!open}>
        <dl>
          <dt>{t('settings.tools.modelName')}</dt><dd><code>{tool.toolName}</code></dd>
          <dt>{t('settings.tools.inputs')}</dt><dd>{t(`settings.tools.inputs.${tool.id}` as MessageKey)}</dd>
          <dt>{t('settings.tools.limits')}</dt>
          <dd>{t('settings.tools.limits.body')} <a href={settingsHref('general')}>{t('settings.general')}</a></dd>
          <dt>{t('settings.tools.reads')}</dt><dd>{t('settings.tools.reads.body')}</dd>
          <dt>{t('settings.tools.usedBy')}</dt>
          <dd>
            <ul className="cx-tool-where">
              {uses.map((use) => (
                <li key={use.agentId}><a href={agentHref(use.agentId)}>{use.agentName}</a> <small>{where(use)}</small></li>
              ))}
              <li>{tuga} <small>{t('settings.tools.tuga')}</small></li>
            </ul>
          </dd>
        </dl>
        <p className="note"><Icon name="info" size={14} /> {t('settings.tools.data')}</p>
      </div>
    </li>
  );
}

function StorageTools({ storage, onRetry }: { storage: Storage; onRetry: () => void }) {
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
  return (
    <section className="cx-tools" aria-labelledby={heading}>
      <div className="cx-tools-h">
        <h3 id={heading}>{t('settings.tools.storage.named', { name: storage.connection.name, place: storage.connection.place })}</h3>
        <small>{t('settings.tools.storage.lead')} <a href={STORAGE_SETTINGS_HREF}>{t('settings.tools.storage.link')}</a>.</small>
      </div>
      <ul>
        {storage.tools.map((tool) => (
          <li key={tool.tool} className="cx-tool">
            <div className="cx-tool-h">
              <b>{t(`storage.tool.${tool.tool}` as MessageKey)}</b> <code>{tool.tool}</code>
              <Kind readOnly={!tool.changesThings} changes={t('settings.tools.changesFiles')} />
              <span className={tool.allowed ? 'cx-tool-state on' : 'cx-tool-state'}>
                {t(tool.allowed ? 'settings.tools.allowed' : 'settings.tools.notAllowed')}
              </span>
            </div>
            <small>{t(`storage.tool.${tool.tool}.about` as MessageKey)}</small>
            <div className="cx-tool-users">
              {tool.usedBy.length === 0 ? <span className="muted">{t('settings.tools.unused')}</span> : (
                <>
                  <span className="muted">{t('settings.tools.usedBy')}</span>
                  {Array.from(new Set(tool.usedBy)).map((name) => (
                    <span key={name} className="cx-tool-name">{name}</span>
                  ))}
                </>
              )}
            </div>
          </li>
        ))}
      </ul>
    </section>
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
