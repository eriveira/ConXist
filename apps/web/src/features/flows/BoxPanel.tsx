import { useId } from 'react';
import { Icon } from '../../components/Icon';
import type { AgentStorageFolder } from '../../domain/storage';
import {
  type Box, type FlowGraph, type IfTaken, type Line, type Repeats, type StartOn, IF_TAKEN, MAX_FILE_NAME, REPEATS, START_ONS,
  boxOf, changeBox, connect, disconnect, fileNameProblem, removeBox, startSettings,
} from '../../domain/flows';
import { useT } from '../../i18n/i18n';
import type { MessageKey } from '../../i18n/messages';
import { agentHref } from '../../navigation';
import { FieldError } from '../agents/FormParts';
import type { Selection } from './FlowBoard';
import { boxName, boxText, type FlowContext } from './flowText';

interface BoxPanelProps {
  graph: FlowGraph;
  selection: Exclude<Selection, null>;
  context: FlowContext;
  /** The folders agents may reach in the workspace's storage, or null without storage (or when it could not load). */
  folders: AgentStorageFolder[] | null;
  disabled: boolean;
  onSelect: (selection: Selection) => void;
  onChange: (graph: FlowGraph, notice?: string) => void;
  onRefused: (message: string) => void;
}

/** The settings of the box or line picked on the canvas, and, for a box, its lines, so all of it works from a keyboard. */
export function BoxPanel(props: BoxPanelProps) {
  const { graph, selection } = props;
  if ('line' in selection) return <LinePanel {...props} line={selection.line} />;
  const box = boxOf(graph, selection.box);
  return box ? <BoxSettings {...props} box={box} /> : null;
}

function LinePanel({ graph, context, line, disabled, onSelect, onChange }: BoxPanelProps & { line: Line }) {
  const t = useT();
  const from = boxName(boxOf(graph, line.from), context, t);
  const to = boxName(boxOf(graph, line.to), context, t);
  return (
    <div className="flow-panel-body">
      <p className="k">{t('flows.panel.line')}</p>
      <h2>{t('flows.panel.lineTitle', { from, to })}</h2>
      <p className="muted">{t('flows.panel.lineCarries', { from })}</p>
      <button type="button" className="btn ghost danger-text" disabled={disabled}
        onClick={() => { onChange(disconnect(graph, line), t('flows.disconnected', { from, to })); onSelect(null); }}>
        <Icon name="trash" size={16} /> {t('flows.panel.removeLine')}
      </button>
    </div>
  );
}

function BoxSettings(props: BoxPanelProps & { box: Box }) {
  const { graph, box, context, disabled, onSelect, onChange, onRefused } = props;
  const t = useT();
  const connectId = useId();
  const text = boxText(box, context, t);
  const name = (id: string) => boxName(boxOf(graph, id), context, t);
  const incoming = graph.lines.filter((line) => line.to === box.id);
  const outgoing = graph.lines.filter((line) => line.from === box.id);
  const targets = box.kind === 'SAVE' ? [] : graph.boxes.filter((each) => each.id !== box.id && each.kind !== 'START');

  function connectTo(id: string) {
    const next = connect(graph, box.id, id);
    if (typeof next === 'string') onRefused(t(`flows.line.${next}` as MessageKey));
    else onChange(next, t('flows.connected', { from: name(box.id), to: name(id) }));
  }

  const lineItem = (line: Line, other: string) => (
    <li key={`${line.from}>${line.to}`}>
      <button type="button" className="link" onClick={() => onSelect({ box: other })}>{name(other)}</button>
      <button type="button" className="btn ghost small" disabled={disabled}
        aria-label={t('flows.panel.removeLineTo', { box: name(other) })}
        onClick={() => onChange(disconnect(graph, line), t('flows.disconnected', { from: name(line.from), to: name(line.to) }))}>
        <Icon name="close" size={14} />
      </button>
    </li>
  );

  return (
    <div className="flow-panel-body">
      <p className="k">{text.kind}</p>
      <h2>{text.title}</h2>
      <fieldset className="flow-fields" disabled={disabled}>
        {box.kind === 'START' && box.start && <StartFields {...props} />}
        {box.kind === 'AGENT' && <AgentFields {...props} />}
        {box.kind === 'SAVE' && <SaveFields {...props} />}
      </fieldset>
      <div className="flow-links">
        {box.kind !== 'START' && (
          <>
            <h3>{t('flows.panel.in')}</h3>
            {incoming.length > 0 ? <ul>{incoming.map((line) => lineItem(line, line.from))}</ul>
              : <p className="muted">{t('flows.panel.inNone')}</p>}
          </>
        )}
        {box.kind !== 'SAVE' && (
          <>
            <h3>{t('flows.panel.out')}</h3>
            {outgoing.length > 0 ? <ul>{outgoing.map((line) => lineItem(line, line.to))}</ul>
              : <p className="muted">{t('flows.panel.outNone')}</p>}
            <div className="field">
              <label htmlFor={connectId}>{t('flows.panel.connect')}</label>
              <select id={connectId} value="" disabled={disabled || targets.length === 0}
                onChange={(event) => { if (event.target.value) connectTo(event.target.value); }}>
                <option value="">{targets.length ? t('flows.panel.connectPick') : t('flows.panel.connectNone')}</option>
                {targets.map((each) => <option key={each.id} value={each.id}>{name(each.id)}</option>)}
              </select>
            </div>
          </>
        )}
      </div>
      <button type="button" className="btn ghost danger-text" disabled={disabled}
        onClick={() => { onChange(removeBox(graph, box.id), t('flows.removed', { box: name(box.id) })); onSelect(null); }}>
        <Icon name="trash" size={16} /> {t('flows.panel.removeBox')}
      </button>
    </div>
  );
}

function StartFields({ graph, box, context, folders, onChange }: BoxPanelProps & { box: Box }) {
  const t = useT();
  const ids = { on: useId(), source: useId(), folder: useId(), repeats: useId(), at: useId(), until: useId(), untilHint: useId() };
  const start = box.start ?? startSettings('BY_HAND');
  const set = (change: Partial<typeof start>) => onChange(changeBox(graph, box.id, { start: { ...start, ...change } }));
  const paths = folders?.map((folder) => folder.path) ?? [];
  if (start.folder && !paths.includes(start.folder)) paths.unshift(start.folder);
  const sourceGone = start.sourceId !== null && !context.sources.some((source) => source.id === start.sourceId);

  return (
    <>
      <div className="field">
        <label htmlFor={ids.on}>{t('flows.panel.startsWhen')}</label>
        <select id={ids.on} value={start.on}
          onChange={(event) => onChange(changeBox(graph, box.id, { start: startSettings(event.target.value as StartOn, start.until) }))}>
          {START_ONS.map((on) => <option key={on} value={on}>{t(`flows.start.${on}` as MessageKey)}</option>)}
        </select>
        <span className="hint">{t(`flows.start.${start.on}.hint` as MessageKey)}</span>
      </div>
      {start.on === 'MEETING_KEPT' && (
        <div className="field">
          <label htmlFor={ids.source}>{t('flows.panel.source')}</label>
          <select id={ids.source} value={start.sourceId ?? ''} onChange={(event) => set({ sourceId: event.target.value || null })}>
            <option value="">{t('flows.box.anySource')}</option>
            {context.sources.map((source) => <option key={source.id} value={source.id}>{source.name}</option>)}
            {sourceGone && <option value={start.sourceId ?? ''}>{t('flows.box.sourceGone')}</option>}
          </select>
        </div>
      )}
      {start.on === 'FILE_LANDS' && (
        <FolderField id={ids.folder} label={t('flows.panel.watchFolder')} value={start.folder} paths={paths}
          none={folders === null ? t('flows.panel.noStorage') : t('flows.panel.noFolders')}
          onPick={(folder) => set({ folder })} />
      )}
      {start.on === 'SCHEDULE' && start.schedule && (
        <div className="field-row">
          <div className="field">
            <label htmlFor={ids.repeats}>{t('flows.panel.repeats')}</label>
            <select id={ids.repeats} value={start.schedule.repeats}
              onChange={(event) => set({ schedule: { ...start.schedule!, repeats: event.target.value as Repeats } })}>
              {REPEATS.map((each) => <option key={each} value={each}>{t(`flows.repeats.${each}` as MessageKey)}</option>)}
            </select>
          </div>
          <div className="field">
            <label htmlFor={ids.at}>{start.schedule.repeats === 'HOURLY' ? t('flows.panel.from') : t('flows.panel.at')}</label>
            <input id={ids.at} type="time" value={start.schedule.at} required
              onChange={(event) => { if (event.target.value) set({ schedule: { ...start.schedule!, at: event.target.value } }); }} />
          </div>
        </div>
      )}
      <div className="field">
        <label htmlFor={ids.until}>{t('flows.panel.until')}</label>
        <div className="until">
          <input id={ids.until} type="date" value={start.until ?? ''} aria-describedby={ids.untilHint}
            onChange={(event) => set({ until: event.target.value || null })} />
          {start.until && (
            <button type="button" className="btn ghost small" onClick={() => set({ until: null })}>{t('flows.panel.noEnd')}</button>
          )}
        </div>
        <span id={ids.untilHint} className="hint">{start.until ? t('flows.panel.untilHint', { date: start.until }) : t('flows.panel.untilNone')}</span>
      </div>
    </>
  );
}

function AgentFields({ graph, box, context, onChange }: BoxPanelProps & { box: Box }) {
  const t = useT();
  const versionId = useId();
  const step = box.agent;
  if (!step?.agentId) return <p className="muted">{t('flows.panel.agentPick')}</p>;
  const agent = context.agents.find((each) => each.id === step.agentId);
  if (!agent || agent.status === 'ARCHIVED') {
    return <p className="alert info"><Icon name="info" /> {t(agent ? 'flows.panel.agentArchived' : 'flows.panel.agentGone')}</p>;
  }
  const versions = Array.from({ length: Math.max(agent.publishedVersion, step.version) }, (_, index) => index + 1);
  const setVersion = (version: number) => onChange(changeBox(graph, box.id, { agent: { ...step, version } }));
  return (
    <>
      <div className="field">
        <label htmlFor={versionId}>{t('flows.panel.version')}</label>
        <select id={versionId} value={step.version} onChange={(event) => setVersion(Number(event.target.value))}>
          {versions.map((number) => (
            <option key={number} value={number} disabled={number > agent.publishedVersion}>
              {number === agent.publishedVersion ? t('flows.panel.versionLatest', { version: number }) : `v${number}`}
            </option>
          ))}
        </select>
        <span className="hint">{t('flows.panel.versionHint')}</span>
      </div>
      {agent.publishedVersion > step.version && (
        <p className="alert info"><Icon name="info" /> {t('flows.box.newer', { version: agent.publishedVersion })}
          <button type="button" className="link" onClick={() => setVersion(agent.publishedVersion)}>
            {t('flows.panel.use', { version: agent.publishedVersion })}
          </button>
        </p>
      )}
      <p className="muted">{t('flows.panel.agentGets')}</p>
      <a className="link" href={agentHref(agent.id)}>{t('flows.panel.openAgent', { name: agent.name })}</a>
    </>
  );
}

function SaveFields({ graph, box, folders, onChange }: BoxPanelProps & { box: Box }) {
  const t = useT();
  const ids = { folder: useId(), file: useId(), fileHint: useId(), fileError: useId(), taken: useId() };
  const save = box.save;
  if (!save) return null;
  const set = (change: Partial<typeof save>) => onChange(changeBox(graph, box.id, { save: { ...save, ...change } }));
  // Only folders agents may write to that are no source's: a source's folder is read only (ADR 0037).
  const paths = folders?.filter((folder) => folder.writable && !folder.source).map((folder) => folder.path) ?? [];
  if (save.folder && !paths.includes(save.folder)) paths.unshift(save.folder);
  const fileProblem = fileNameProblem(save.fileName);
  return (
    <>
      <FolderField id={ids.folder} label={t('flows.panel.saveFolder')} value={save.folder} paths={paths}
        none={folders === null ? t('flows.panel.noStorage') : t('flows.panel.noWritable')}
        onPick={(folder) => set({ folder })} />
      <div className="field">
        <label htmlFor={ids.file}>{t('flows.panel.fileName')}</label>
        <input id={ids.file} type="text" value={save.fileName} maxLength={MAX_FILE_NAME + 20} spellCheck={false}
          aria-invalid={fileProblem !== null}
          aria-describedby={fileProblem ? `${ids.fileError} ${ids.fileHint}` : ids.fileHint}
          onChange={(event) => set({ fileName: event.target.value })} />
        {fileProblem && <FieldError id={ids.fileError}>{t(`flows.fileName.${fileProblem}` as MessageKey, { max: MAX_FILE_NAME })}</FieldError>}
        <span id={ids.fileHint} className="hint">{t('flows.panel.fileNameHint')}</span>
      </div>
      <fieldset className="field radio-group">
        <legend>{t('flows.panel.ifTaken')}</legend>
        {IF_TAKEN.map((each) => (
          <label key={each} className="radio">
            <input type="radio" name={ids.taken} value={each} checked={save.ifTaken === each}
              onChange={() => set({ ifTaken: each as IfTaken })} />
            {t(`flows.ifTaken.${each}` as MessageKey)}
          </label>
        ))}
      </fieldset>
    </>
  );
}

interface FolderFieldProps {
  id: string;
  label: string;
  value: string | null;
  paths: string[];
  /** Why there is nothing to pick. */
  none: string;
  onPick: (folder: string | null) => void;
}

function FolderField({ id, label, value, paths, none, onPick }: FolderFieldProps) {
  const t = useT();
  return (
    <div className="field">
      <label htmlFor={id}>{label}</label>
      <select id={id} value={value ?? ''} disabled={paths.length === 0} onChange={(event) => onPick(event.target.value || null)}>
        <option value="">{paths.length ? t('flows.panel.folderPick') : none}</option>
        {paths.map((path) => <option key={path} value={path}>{path}</option>)}
      </select>
      {paths.length === 0 && <span className="hint">{t('flows.panel.foldersWhere')}</span>}
    </div>
  );
}
