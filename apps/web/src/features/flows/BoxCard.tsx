import { useEffect, useId, useRef, type CSSProperties, type KeyboardEvent, type ReactNode } from 'react';
import { Icon } from '../../components/Icon';
import type { AgentStorageFolder } from '../../domain/storage';
import {
  type Box, type FlowGraph, type IfTaken, type Line, IF_TAKEN, MAX_FILE_NAME, boxOf, changeBox, connect, disconnect,
  fileNameProblem,
} from '../../domain/flows';
import { useT } from '../../i18n/i18n';
import type { MessageKey } from '../../i18n/messages';
import { agentHref } from '../../navigation';
import { FieldError } from '../agents/FormParts';
import type { Selection } from './FlowBoard';
import { boxName, boxText, type FlowContext } from './flowText';

interface BoxCardProps {
  graph: FlowGraph;
  selection: Exclude<Selection, null>;
  context: FlowContext;
  /** The folders agents may reach in the workspace's storage, or null without storage (or when it could not load). */
  folders: AgentStorageFolder[] | null;
  disabled: boolean;
  /** Where the card sits on the canvas, beside its box or on its line. */
  style: CSSProperties;
  onSelect: (selection: Selection) => void;
  onChange: (graph: FlowGraph, notice?: string) => void;
  onRefused: (message: string) => void;
  /** Done, Escape or a removal (`removed`): the card closes and focus goes back to the canvas. */
  onClose: (removed?: boolean) => void;
  /** Asks before the box leaves the flow. */
  onRemove: (boxId: string) => void;
}

/**
 * The small card that opens beside the box or on the line picked on the canvas (mock v4): a box's own settings, its
 * lines so all of it works from a keyboard, Remove and Done. Changes apply at once and the draft saves on its own.
 */
export function BoxCard(props: BoxCardProps) {
  const { graph, selection } = props;
  if ('line' in selection) return <LineCard {...props} line={selection.line} />;
  const box = boxOf(graph, selection.box);
  return box ? <BoxSettings {...props} box={box} /> : null;
}

function Card({ title, kind, style, onClose, children, footer }: {
  title: string; kind: string; style: CSSProperties; onClose: (removed?: boolean) => void; children: ReactNode; footer: ReactNode;
}) {
  const root = useRef<HTMLDivElement>(null);
  const titleId = useId();

  useEffect(() => {
    const card = root.current;
    card?.scrollIntoView?.({ block: 'nearest', inline: 'nearest' });
    card?.querySelector<HTMLElement>('h2')?.focus({ preventScroll: true });
  }, [title]);

  function onKeyDown(event: KeyboardEvent<HTMLDivElement>) {
    if (event.key !== 'Escape') return;
    event.stopPropagation();
    onClose();
  }

  return (
    <div ref={root} className="flow-card" role="dialog" aria-labelledby={titleId} style={style} onKeyDown={onKeyDown}>
      <p className="k">{kind}</p>
      <h2 id={titleId} tabIndex={-1}>{title}</h2>
      {children}
      <div className="flow-card-foot">{footer}</div>
    </div>
  );
}

function LineCard({ graph, context, line, disabled, style, onChange, onClose }: BoxCardProps & { line: Line }) {
  const t = useT();
  const from = boxName(boxOf(graph, line.from), context, t);
  const to = boxName(boxOf(graph, line.to), context, t);
  return (
    <Card title={t('flows.panel.lineTitle', { from, to })} kind={t('flows.panel.line')} style={style} onClose={onClose}
      footer={(
        <>
          <button type="button" className="btn ghost danger-text" disabled={disabled}
            onClick={() => { onChange(disconnect(graph, line), t('flows.disconnected', { from, to })); onClose(true); }}>
            <Icon name="trash" size={16} /> {t('flows.panel.remove')}
          </button>
          <button type="button" className="btn primary" onClick={() => onClose()}>{t('flows.panel.done')}</button>
        </>
      )}>
      <p className="muted">{t('flows.panel.lineCarries', { from })}</p>
    </Card>
  );
}

function BoxSettings(props: BoxCardProps & { box: Box }) {
  const { graph, box, context, disabled, style, onSelect, onChange, onRefused, onClose, onRemove } = props;
  const t = useT();
  const connectId = useId();
  const text = boxText(box, context, t);
  const name = (id: string) => boxName(boxOf(graph, id), context, t);
  const outgoing = graph.lines.filter((line) => line.from === box.id);
  const incoming = graph.lines.filter((line) => line.to === box.id);
  const targets = box.kind === 'SAVE' ? []
    : graph.boxes.filter((each) => each.id !== box.id && each.kind !== 'SOURCE' && !outgoing.some((line) => line.to === each.id));

  function connectTo(id: string) {
    const next = connect(graph, box.id, id);
    if (typeof next === 'string') onRefused(t(`flows.line.${next}` as MessageKey));
    else onChange(next, t('flows.connected', { from: name(box.id), to: name(id) }));
  }

  const lineItem = (line: Line, other: string) => (
    <li key={`${line.from}>${line.to}`}>
      <button type="button" className="link" onClick={() => onSelect({ box: other })}>{name(other)}</button>
      <button type="button" className="icon-btn" disabled={disabled}
        aria-label={t('flows.panel.removeLineTo', { box: name(other) })}
        onClick={() => onChange(disconnect(graph, line), t('flows.disconnected', { from: name(line.from), to: name(line.to) }))}>
        <Icon name="close" size={16} />
      </button>
    </li>
  );

  return (
    <Card title={text.title} kind={text.kind} style={style} onClose={onClose}
      footer={(
        <>
          <button type="button" className="btn ghost danger-text" disabled={disabled}
            onClick={() => onRemove(box.id)}>
            <Icon name="trash" size={16} /> {t('flows.panel.remove')}
          </button>
          <button type="button" className="btn primary" onClick={() => onClose()}>{t('flows.panel.done')}</button>
        </>
      )}>
      <fieldset className="flow-fields" disabled={disabled}>
        {box.kind === 'SOURCE' && <SourceFields {...props} />}
        {box.kind === 'AGENT' && <AgentFields {...props} />}
        {box.kind === 'SAVE' && <SaveFields {...props} />}
        {(incoming.length > 0 || outgoing.length > 0 || targets.length > 0) && (
          <details className="flow-links">
            <summary>{t('flows.panel.lines', { count: incoming.length + outgoing.length })}</summary>
            {incoming.length > 0 && (
              <>
                <h3>{t('flows.panel.in')}</h3>
                <ul>{incoming.map((line) => lineItem(line, line.from))}</ul>
              </>
            )}
            {outgoing.length > 0 && (
              <>
                <h3>{t('flows.panel.out')}</h3>
                <ul>{outgoing.map((line) => lineItem(line, line.to))}</ul>
              </>
            )}
            {targets.length > 0 && (
              <div className="field">
                <label htmlFor={connectId}>{t('flows.panel.connect')}</label>
                <select id={connectId} value="" onChange={(event) => { if (event.target.value) connectTo(event.target.value); }}>
                  <option value="">{t('flows.panel.connectPick')}</option>
                  {targets.map((each) => <option key={each.id} value={each.id}>{name(each.id)}</option>)}
                </select>
              </div>
            )}
          </details>
        )}
      </fieldset>
    </Card>
  );
}

function SourceFields({ box, context }: BoxCardProps & { box: Box }) {
  const t = useT();
  const source = box.source;
  if (!source) return null;
  if (source.folder) {
    // While the folders could not load, the card says what the box reads, not that agents can't read it.
    return (context.readingFolders?.includes(source.folder) ?? true)
      ? <p className="muted">{t('flows.panel.readsFolder', { folder: source.folder })}</p>
      : <p className="alert info"><Icon name="info" /> {t('flows.panel.folderOff', { folder: source.folder })}</p>;
  }
  if (source.connectionId) {
    return (context.connections?.some((each) => each.id === source.connectionId) ?? true)
      ? <p className="muted">{t('flows.panel.readsLive')}</p>
      : <p className="alert info"><Icon name="info" /> {t('flows.panel.connectionGone')}</p>;
  }
  const gone = !context.sources.some((each) => each.id === source.sourceId);
  return gone ? <p className="alert info"><Icon name="info" /> {t('flows.panel.sourceGone')}</p>
    : <p className="muted">{t('flows.panel.readsSource')}</p>;
}

function AgentFields({ graph, box, context, onChange }: BoxCardProps & { box: Box }) {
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
      <a className="link" href={agentHref(agent.id)}>{t('flows.panel.openAgent', { name: agent.name })}</a>
    </>
  );
}

function SaveFields({ graph, box, folders, onChange }: BoxCardProps & { box: Box }) {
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
