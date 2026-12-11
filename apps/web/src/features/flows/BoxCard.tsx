import { useEffect, useId, useRef, useState, type CSSProperties, type KeyboardEvent, type ReactNode } from 'react';
import { Icon } from '../../components/Icon';
import { type StorageFolderEntry, folderPath } from '../../domain/storage';
import {
  type Box, DEFAULT_GATE, type FlowGraph, GATE_WAITS, type GateSettings, type Line, MAX_GATE_LOOK_FOR, MAX_GATE_NAME, boxOf,
  changeBox, disconnect, saveFolderProblem,
} from '../../domain/flows';
import { useT } from '../../i18n/i18n';
import type { MessageKey } from '../../i18n/messages';
import { FieldError } from '../../components/FormParts';
import type { Selection } from './FlowBoard';
import { boxName, boxText, type FlowContext, waitText } from './flowText';
import { Select } from '../../components/Select';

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
  onChange: (graph: FlowGraph, notice?: string) => void;
  /** Done, Escape or a removal (`removed`): the card closes and focus goes back to the canvas. */
  onClose: (removed?: boolean) => void;
  /** Opens the agent of an agent box inside the flow (ADR 0050). */
  onOpenAgent?: (boxId: string, agentId: string) => void;
  /** Asks before the box leaves the flow. */
  onRemove: (boxId: string) => void;
}

/**
 * The settings of the box or line picked on the canvas: a box's open inside the box as it grows in place (ADR 0049),
 * a line's in a small card on it: a box's own settings, Remove and Done. Lines are drawn and removed on the canvas,
 * from a keyboard too (FlowBoard). Changes apply at once and the draft saves on its own.
 */
export function BoxCard(props: BoxCardProps) {
  const { graph, selection } = props;
  if ('line' in selection) return <LineCard {...props} line={selection.line} />;
  const box = boxOf(graph, selection.box);
  return box ? <BoxSettings {...props} box={box} /> : null;
}

function Card({ title, kind, style, inline = false, onClose, children, footer }: {
  title: string; kind: string; style?: CSSProperties; inline?: boolean; onClose: (removed?: boolean) => void; children?: ReactNode; footer: ReactNode;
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
    </Card>
  );
}

function BoxSettings(props: BoxCardProps & { box: Box }) {
  const { box, context, disabled, style, inline, onClose, onRemove } = props;
  const t = useT();
  const text = boxText(box, context, t);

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
    return (context.readingFolders?.some((each) => each.folder === source.folder) ?? true) ? null
      : <p className="alert info"><Icon name="info" /> {t('flows.panel.folderOff', { folder: source.folder })}</p>;
  }
  if (source.connectionId) {
    return (context.connections?.some((each) => each.id === source.connectionId) ?? true) ? null
      : <p className="alert info"><Icon name="info" /> {t('flows.panel.connectionGone')}</p>;
  }
  const gone = !context.sources.some((each) => each.id === source.sourceId);
  return gone ? <p className="alert info"><Icon name="info" /> {t('flows.panel.sourceGone')}</p> : null;
}

function AgentFields({ box, context, onOpenAgent }: BoxCardProps & { box: Box }) {
  const t = useT();
  const step = box.agent;
  if (!step?.agentId) return <p className="muted">{t('flows.panel.agentPick')}</p>;
  const agent = context.agents.find((each) => each.id === step.agentId);
  if (!agent || agent.status === 'ARCHIVED') {
    return <p className="alert info"><Icon name="info" /> {t(agent ? 'flows.panel.agentArchived' : 'flows.panel.agentGone')}</p>;
  }
  return (
    <>
      <button type="button" className="link" data-open-agent onClick={() => onOpenAgent?.(box.id, agent.id)}>
        {t('flows.panel.openAgent', { name: agent.name })}
      </button>
    </>
  );
}

/** The option of the folder list that opens a field for a new folder's name. */
const NEW_FOLDER = '\u0000new';

function SaveFields({ graph, box, storage, onChange }: BoxCardProps & { box: Box }) {
  const t = useT();
  const ids = { folder: useId(), error: useId() };
  const save = box.save;
  const [typed, setTyped] = useState(save?.folder ?? '');
  const [naming, setNaming] = useState(false);
  useEffect(() => { setTyped(save?.folder ?? ''); setNaming(false); }, [save?.folder]);
  if (!save) return null;
  // Any folder of the workspace's own, or a new one; never a source's folder or ConXist's own (ADR 0046).
  const own = storage.folders?.filter((folder) => folder.kind === 'OWN').map((folder) => folder.path) ?? [];
  const closed = storage.folders?.filter((folder) => folder.kind !== 'OWN').map((folder) => folder.path) ?? [];
  // While the folders could not load, the folder is typed (owner, 2026-12-11: otherwise a list to pick from).
  const typing = naming || storage.folders === null;
  const problem = typing ? saveFolderProblem(typed, closed) : null;
  const where = storage.place ? t('flows.save.whereR2', { place: storage.place }) : t('storage.conxist.name');
  const commit = () => {
    const path = folderPath(typed);
    if (problem) return;
    if (path && path !== (save.folder ?? '')) onChange(changeBox(graph, box.id, { save: { ...save, folder: path } }));
    else if (storage.folders !== null) { setTyped(save.folder ?? ''); setNaming(false); }
  };
  const picked = save.folder ?? '';
  const options = [
    ...[...own, ...(picked && !own.includes(picked) ? [picked] : [])].map((path) => ({ value: path, label: path })),
    { value: NEW_FOLDER, label: t('flows.save.newFolder') },
  ];
  return (
    <>
      <p className="save-where"><Icon name="storage" /> {t('flows.save.savesIn', { where })}</p>
      <div className="field">
        <label htmlFor={ids.folder}>{t(typing && storage.folders !== null ? 'flows.save.newFolderName' : 'flows.panel.saveFolder')}</label>
        {typing ? (
          <input id={ids.folder} type="text" value={typed} placeholder={t('flows.save.folderExample')}
            spellCheck={false} autoComplete="off" maxLength={300} aria-invalid={problem !== null}
            aria-describedby={problem ? ids.error : undefined} autoFocus={naming}
            onChange={(event) => setTyped(event.target.value)} onBlur={commit}
            onKeyDown={(event) => {
              if (event.key === 'Enter') { event.preventDefault(); commit(); }
              if (event.key === 'Escape' && naming) { event.preventDefault(); event.stopPropagation(); setTyped(picked); setNaming(false); }
            }} />
        ) : (
          <Select id={ids.folder} value={picked} options={options} placeholder={t('flows.panel.folderPick')}
            onChange={(value) => {
              if (value === NEW_FOLDER) { setTyped(''); setNaming(true); return; }
              onChange(changeBox(graph, box.id, { save: { ...save, folder: value } }));
            }} />
        )}
        {problem && <FieldError id={ids.error}>{t(`flows.save.folder.${problem}` as MessageKey)}</FieldError>}
      </div>
    </>
  );
}

/**
 * A gate's settings (owner, 2026-12-07): what the person is asked, what to look for (shown to them, never to a model)
 * and how long the run waits. Text applies when the field is left, like the folder of Save to a folder.
 */
function GateFields({ graph, box, onChange }: BoxCardProps & { box: Box }) {
  const t = useT();
  const ids = { name: useId(), lookFor: useId(), wait: useId() };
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
      <div className="field">
        <label htmlFor={ids.name}>{t('flows.gate.name')}</label>
        <input id={ids.name} type="text" value={name} maxLength={MAX_GATE_NAME} autoComplete="off"
          onChange={(event) => setName(event.target.value)}
          onBlur={() => change({ name: name.trim() || DEFAULT_GATE.name })}
          onKeyDown={(event) => { if (event.key === 'Enter') { event.preventDefault(); change({ name: name.trim() || DEFAULT_GATE.name }); } }} />
      </div>
      <div className="field">
        <label htmlFor={ids.lookFor}>{t('flows.gate.lookFor')}</label>
        <textarea id={ids.lookFor} rows={3} value={lookFor} maxLength={MAX_GATE_LOOK_FOR}
          placeholder={t('flows.gate.lookForExample')}
          onChange={(event) => setLookFor(event.target.value)} onBlur={() => change({ lookFor: lookFor.trim() })} />
      </div>
      <div className="field">
        <label htmlFor={ids.wait}>{t('flows.gate.wait')}</label>
        <Select id={ids.wait} value={gate.waitHours}
          onChange={(waitHours) => change({ waitHours })}
          options={[...((GATE_WAITS as readonly number[]).includes(gate.waitHours) ? [] : [gate.waitHours]), ...GATE_WAITS]
            .map((hours) => ({ value: hours, label: waitText(hours, t) }))} />
      </div>
    </>
  );
}
