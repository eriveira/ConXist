import { useEffect, useId, useRef, useState, type CSSProperties, type KeyboardEvent, type ReactNode } from 'react';
import { Icon } from '../../components/Icon';
import { type StorageFolderEntry, folderPath } from '../../domain/storage';
import {
  type Box, DEFAULT_GATE, type FlowGraph, GATE_WAITS, type GateSettings, type Line, MAX_GATE_LOOK_FOR, MAX_GATE_NAME, boxOf,
  changeBox, connect, disconnect, saveFolderProblem,
} from '../../domain/flows';
import { useT } from '../../i18n/i18n';
import type { MessageKey } from '../../i18n/messages';
import { agentHref } from '../../navigation';
import { FieldError } from '../agents/FormParts';
import type { Selection } from './FlowBoard';
import { boxName, boxText, type FlowContext, waitText } from './flowText';

/**
 * Where Save to a folder saves (ADR 0046): the workspace's own storage, its R2 bucket and folder (`place`) or, with
 * none, ConXist's storage (`place` null); and its top folders, or null when they could not load.
 */
export interface SaveStorage {
  place: string | null;
  folders: StorageFolderEntry[] | null;
}

export const NO_SAVE_STORAGE: SaveStorage = { place: null, folders: null };

interface BoxCardProps {
  graph: FlowGraph;
  selection: Exclude<Selection, null>;
  context: FlowContext;
  /** Where Save to a folder boxes save. */
  storage: SaveStorage;
  disabled: boolean;
  /** Where a line's card sits on the canvas, on its line. */
  style?: CSSProperties;
  /** A box's settings open inside the box itself, which grows in place (ADR 0049); its head already names it. */
  inline?: boolean;
  onSelect: (selection: Selection) => void;
  onChange: (graph: FlowGraph, notice?: string) => void;
  onRefused: (message: string) => void;
  /** Done, Escape or a removal (`removed`): the card closes and focus goes back to the canvas. */
  onClose: (removed?: boolean) => void;
  /** Asks before the box leaves the flow. */
  onRemove: (boxId: string) => void;
}

/**
 * The settings of the box or line picked on the canvas: a box's open inside the box as it grows in place (ADR 0049),
 * a line's in a small card on it. A box's own settings, its lines so all of it works from a keyboard, Remove and Done. Changes apply at once and the draft saves on its own.
 */
export function BoxCard(props: BoxCardProps) {
  const { graph, selection } = props;
  if ('line' in selection) return <LineCard {...props} line={selection.line} />;
  const box = boxOf(graph, selection.box);
  return box ? <BoxSettings {...props} box={box} /> : null;
}

function Card({ title, kind, style, inline = false, onClose, children, footer }: {
  title: string; kind: string; style?: CSSProperties; inline?: boolean; onClose: (removed?: boolean) => void; children: ReactNode; footer: ReactNode;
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
    <div ref={root} className={inline ? 'flow-card fbox-body' : 'flow-card'} role="dialog" aria-labelledby={titleId} style={style}
      onKeyDown={onKeyDown}>
      {!inline && <p className="k">{kind}</p>}
      <h2 id={titleId} tabIndex={-1} className={inline ? 'sr-only' : undefined}>{title}</h2>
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
  const { graph, box, context, disabled, style, inline, onSelect, onChange, onRefused, onClose, onRemove } = props;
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
    <Card title={text.title} kind={text.kind} style={style} inline={inline} onClose={onClose}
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
        {box.kind === 'GATE' && <GateFields {...props} />}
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
    return (context.readingFolders?.some((each) => each.folder === source.folder) ?? true)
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

function SaveFields({ graph, box, storage, onChange }: BoxCardProps & { box: Box }) {
  const t = useT();
  const ids = { folder: useId(), list: useId(), hint: useId(), error: useId() };
  const save = box.save;
  const [typed, setTyped] = useState(save?.folder ?? '');
  useEffect(() => setTyped(save?.folder ?? ''), [save?.folder]);
  if (!save) return null;
  // Any folder of the workspace's own, or a new one; never a source's folder or ConXist's own (ADR 0046).
  const own = storage.folders?.filter((folder) => folder.kind === 'OWN').map((folder) => folder.path) ?? [];
  const closed = storage.folders?.filter((folder) => folder.kind !== 'OWN').map((folder) => folder.path) ?? [];
  const problem = saveFolderProblem(typed, closed);
  const commit = () => {
    const path = folderPath(typed);
    if (problem || path === (save.folder ?? '')) return;
    onChange(changeBox(graph, box.id, { save: { ...save, folder: path || null } }));
  };
  return (
    <>
      <p className="muted">{storage.place ? t('flows.save.where', { place: storage.place }) : t('flows.save.whereConxist')}</p>
      <div className="field">
        <label htmlFor={ids.folder}>{t('flows.panel.saveFolder')}</label>
        <input id={ids.folder} type="text" list={ids.list} value={typed} placeholder={t('flows.save.folderExample')}
          spellCheck={false} autoComplete="off" maxLength={300} aria-invalid={problem !== null}
          aria-describedby={problem ? `${ids.error} ${ids.hint}` : ids.hint}
          onChange={(event) => setTyped(event.target.value)} onBlur={commit}
          onKeyDown={(event) => { if (event.key === 'Enter') { event.preventDefault(); commit(); } }} />
        <datalist id={ids.list}>{own.map((path) => <option key={path} value={path} />)}</datalist>
        {problem && <FieldError id={ids.error}>{t(`flows.save.folder.${problem}` as MessageKey)}</FieldError>}
        <span id={ids.hint} className="hint">{t('flows.save.folderHint')}</span>
      </div>
      <p className="hint">{t('flows.save.naming')}</p>
    </>
  );
}

/**
 * A gate's settings (owner, 2026-12-07): what the person is asked, what to look for (shown to them, never to a model)
 * and how long the run waits. Text applies when the field is left, like the folder of Save to a folder.
 */
function GateFields({ graph, box, onChange }: BoxCardProps & { box: Box }) {
  const t = useT();
  const ids = { name: useId(), lookFor: useId(), lookForHint: useId(), wait: useId(), waitHint: useId() };
  const gate = box.gate ?? DEFAULT_GATE;
  const [name, setName] = useState(gate.name);
  const [lookFor, setLookFor] = useState(gate.lookFor);
  useEffect(() => setName(gate.name), [gate.name]);
  useEffect(() => setLookFor(gate.lookFor), [gate.lookFor]);
  const change = (next: Partial<GateSettings>) => {
    const changed = { ...gate, ...next };
    if (changed.name !== gate.name || changed.lookFor !== gate.lookFor || changed.waitHours !== gate.waitHours) {
      onChange(changeBox(graph, box.id, { gate: changed }));
    }
  };
  return (
    <>
      <p className="muted">{t('flows.gate.what')}</p>
      <div className="field">
        <label htmlFor={ids.name}>{t('flows.gate.name')}</label>
        <input id={ids.name} type="text" value={name} maxLength={MAX_GATE_NAME} autoComplete="off"
          onChange={(event) => setName(event.target.value)}
          onBlur={() => change({ name: name.trim() || DEFAULT_GATE.name })}
          onKeyDown={(event) => { if (event.key === 'Enter') { event.preventDefault(); change({ name: name.trim() || DEFAULT_GATE.name }); } }} />
      </div>
      <div className="field">
        <label htmlFor={ids.lookFor}>{t('flows.gate.lookFor')}</label>
        <textarea id={ids.lookFor} rows={3} value={lookFor} maxLength={MAX_GATE_LOOK_FOR} aria-describedby={ids.lookForHint}
          placeholder={t('flows.gate.lookForExample')}
          onChange={(event) => setLookFor(event.target.value)} onBlur={() => change({ lookFor: lookFor.trim() })} />
        <span id={ids.lookForHint} className="hint">{t('flows.gate.lookForHint')}</span>
      </div>
      <div className="field">
        <label htmlFor={ids.wait}>{t('flows.gate.wait')}</label>
        <select id={ids.wait} value={gate.waitHours} aria-describedby={ids.waitHint}
          onChange={(event) => change({ waitHours: Number(event.target.value) })}>
          {(GATE_WAITS as readonly number[]).includes(gate.waitHours) ? null
            : <option value={gate.waitHours}>{waitText(gate.waitHours, t)}</option>}
          {GATE_WAITS.map((hours) => <option key={hours} value={hours}>{waitText(hours, t)}</option>)}
        </select>
        <span id={ids.waitHint} className="hint">{t('flows.gate.waitHint')}</span>
      </div>
    </>
  );
}
