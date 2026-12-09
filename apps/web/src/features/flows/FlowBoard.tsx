import { useCallback, useEffect, useId, useRef, useState, type CSSProperties, type KeyboardEvent, type PointerEvent as ReactPointerEvent } from 'react';
import { Icon } from '../../components/Icon';
import {
  type Box, DEFAULT_GATE, type FlowGraph, type Line, BOX_WIDTH, GRID, MAX_BOXES, OPEN_BOX_WIDTH, PORT_Y, addAfter, boxOf, canvasSize,
  changeBox, connect, curve, freeSpot, inPort, makeRoom, newBox, nextBoxId, type OrderStep, outPort, placed, refusal, removeBox,
} from '../../domain/flows';
import { type RunView, linePaint, stateOf } from '../../domain/flowRuns';
import { useT } from '../../i18n/i18n';
import type { MessageKey } from '../../i18n/messages';
import { BoxCard, type SaveStorage } from './BoxCard';
import { type AddChoice, FlowAddMenu, addChoices } from './FlowAddMenu';
import { boxName, boxText, type FlowContext, orderText } from './flowText';
import { FlowAgent } from './FlowAgent';
import { RemoveBoxConfirm } from './RemoveBoxConfirm';
import { useGrowing } from './useGrowing';

/** What is picked on the canvas: a box or a line, whose card is open, or nothing. */
export type Selection = { box: string } | { line: Line } | null;

interface FlowBoardProps {
  graph: FlowGraph;
  context: FlowContext;
  /** Where Save to a folder boxes save: the workspace's storage and its folders. */
  storage: SaveStorage;
  /** Boxes with something to fix, outlined on the canvas. */
  flagged: ReadonlySet<string>;
  selection: Selection;
  /** While the draft can't save, such as after another tab changed it: nothing on the canvas changes. */
  disabled: boolean;
  onSelect: (selection: Selection) => void;
  onChange: (graph: FlowGraph, notice?: string) => void;
  /** A line or a box the canvas refused, said in the person's language. */
  onRefused: (message: string) => void;
  /** After an agent opened in the flow closes: its versions may have changed, so the agents load again. */
  onAgentClosed?: () => void;
  /** With Show order on (ADR 0053): where each box comes in the order the lines give; a box missing from it won't run. */
  order?: ReadonlyMap<string, OrderStep> | null;
  /**
   * A run shown on the canvas (ADR 0054): each box says where it is, the lines show the work, and nothing can be
   * changed. Picking a box shows only its log lines.
   */
  run?: RunPaint | null;
}

/** What the canvas needs to show a run. */
export interface RunPaint {
  view: RunView;
  /** The line under each box, such as "Waiting for Decision logger". */
  note: (boxId: string) => string;
  /** The box lit from the log. */
  lit: string | null;
  /** The box whose log lines alone show. */
  only: string | null;
  onPick: (boxId: string) => void;
  /** Opens the check of a gate asking a person (ADR 0059). */
  onCheck?: (boxId: string) => void;
}

type Drag =
  | { kind: 'move'; id: string; offsetX: number; offsetY: number; x: number; y: number; moved: boolean }
  | { kind: 'connect'; from: string; x: number; y: number };

/** Where the Add menu opened: in the middle of an empty canvas, from the corner, or after a box. */
type Adding = { from: 'center' } | { from: 'corner' } | { from: 'box'; after: string };

/** The "+" after a box sits this far right of the box. */
const PLUS_GAP = 22;
/** The remove confirmation opens under its box: the box's height and a small gap. */
const CONFIRM_TOP = 92;
/** Where focus goes after a removal: the Add button, in the corner or in the middle of an empty canvas. */
const ADD = '';

/**
 * The canvas (ADR 0044, mock v4): an empty flow shows one Add in the middle; then Add sits in the corner and each box
 * that leads nowhere yet has a "+" to add the next piece already connected. A box's right dot is dragged to another
 * box's left dot to connect them, and a line that can't work is refused with the reason. A box clicked grows in place
 * into its settings while the boxes after it slide aside and the lines follow (ADR 0049); a line opens a small card on it. A box's remove button, its card or the Delete key asks before it leaves the flow. From a keyboard, a
 * box moves with the arrow keys, L draws a line from it to the next box picked with Enter, and Tab reaches each line.
 */
export function FlowBoard(props: FlowBoardProps) {
  const { graph, context, storage, flagged, selection, disabled, onSelect, onChange, onRefused, onAgentClosed, order, run } = props;
  const t = useT();
  const root = useRef<HTMLDivElement>(null);
  const board = useRef<HTMLDivElement>(null);
  const [drag, setDrag] = useState<Drag | null>(null);
  const [adding, setAdding] = useState<Adding | null>(null);
  /** The box whose removal is being asked about. */
  const [removing, setRemoving] = useState<string | null>(null);
  /** From a keyboard (L on a box), the box a line is being drawn from, until the next box is picked. */
  const [linking, setLinking] = useState<string | null>(null);
  /** The agent opened from its box, growing out of it over the flow (ADR 0050). */
  const [agentOpen, setAgentOpen] = useState<{ box: string; agentId: string; version: number } | null>(null);
  // While the draft can't save, nothing is removed: an open confirmation closes.
  useEffect(() => { if (disabled) setRemoving(null); }, [disabled]);
  const opener = useRef<HTMLElement | null>(null);
  const focusNext = useRef<string | null>(null);
  const suppressClick = useRef(false);
  const keysId = useId();
  const growing = useGrowing(selection && 'box' in selection ? selection.box : null);
  const grow = (OPEN_BOX_WIDTH - BOX_WIDTH) * growing.progress;
  const width = (box: Box) => (box.id === growing.id ? BOX_WIDTH + grow : BOX_WIDTH);

  const moved = drag?.kind === 'move' && drag.moved ? changeBox(graph, drag.id, { x: drag.x, y: drag.y }) : graph;
  const shown = makeRoom(graph, moved, growing.id, grow, drag?.kind === 'move' ? drag.id : undefined);
  const size = canvasSize(shown);
  const name = (box: Box | undefined) => boxName(box, context, t);

  // A box just added, or whose card just closed, takes focus once it is drawn; after a removal, Add does.
  useEffect(() => {
    if (focusNext.current === null) return;
    const target = focusNext.current === ADD
      ? root.current?.querySelector<HTMLElement>('[data-add-opener]')
      : board.current?.querySelector<HTMLElement>(`[data-box="${CSS.escape(focusNext.current)}"] .fbox-head`);
    focusNext.current = null;
    target?.focus();
  });

  function point(event: { clientX: number; clientY: number }) {
    const rect = board.current?.getBoundingClientRect();
    return { x: event.clientX - (rect?.left ?? 0), y: event.clientY - (rect?.top ?? 0) };
  }

  function openAdd(where: Adding) {
    opener.current = document.activeElement as HTMLElement | null;
    onSelect(null);
    setAdding(where);
  }

  const closeAdd = useCallback(() => {
    setAdding(null);
    opener.current?.focus();
  }, []);

  function pick(choice: AddChoice) {
    if (graph.boxes.length >= MAX_BOXES) {
      onRefused(t('flows.refused.tooMany', { count: MAX_BOXES }));
      return;
    }
    const after = adding?.from === 'box' ? boxOf(graph, adding.after) : undefined;
    const spot = freeSpot(graph, after);
    const id = nextBoxId(graph);
    const box = choice.kind === 'SOURCE' ? newBox(id, 'SOURCE', spot.x, spot.y, { source: choice.source })
      : choice.kind === 'AGENT' ? newBox(id, 'AGENT', spot.x, spot.y, { agent: { agentId: choice.agentId, version: choice.version } })
        : choice.kind === 'GATE' ? newBox(id, 'GATE', spot.x, spot.y, { gate: { ...DEFAULT_GATE, name: t('flows.gate.defaultName') } })
          : newBox(id, 'SAVE', spot.x, spot.y);
    const added = addAfter(graph, box, after?.id);
    onChange(added.graph, added.connected ? t('flows.addedAfter', { box: name(box), after: name(after) })
      : t('flows.added', { box: name(box) }));
    setAdding(null);
    // Save to a folder needs its folder and a gate its name, so their card opens; anything else is ready, and takes focus.
    if (box.kind === 'SAVE' || box.kind === 'GATE') onSelect({ box: id });
    else focusNext.current = id;
  }

  function closeCard(removed = false) {
    if (removed) focusNext.current = ADD;
    else if (selection && 'box' in selection) focusNext.current = selection.box;
    else if (selection && 'line' in selection) focusNext.current = selection.line.from;
    onSelect(null);
  }

  function askRemove(id: string) {
    setAdding(null);
    onSelect(null);
    setRemoving(id);
  }

  function remove(box: Box) {
    onChange(removeBox(graph, box.id), t('flows.removed', { box: name(box) }));
    setRemoving(null);
    focusNext.current = ADD;
  }

  const keep = useCallback((stay = false) => {
    setRemoving((id) => {
      if (id !== null && !stay) focusNext.current = id;
      return null;
    });
  }, []);

  function line(from: string, to: string) {
    const next = connect(graph, from, to);
    if (typeof next === 'string') {
      onRefused(t(`flows.line.${next}` as MessageKey));
      return;
    }
    onChange(next, t('flows.connected', { from: name(boxOf(graph, from)), to: name(boxOf(graph, to)) }));
  }

  // Moving a box by its head.
  function onHeadDown(event: ReactPointerEvent<HTMLButtonElement>, box: Box) {
    if (event.button !== 0 || disabled) return;
    const at = point(event);
    event.currentTarget.setPointerCapture?.(event.pointerId);
    // From where the box shows, which may have slid aside for an open box.
    const where = boxOf(shown, box.id) ?? box;
    setDrag({ kind: 'move', id: box.id, offsetX: at.x - where.x, offsetY: at.y - where.y, x: where.x, y: where.y, moved: false });
  }

  function onHeadMove(event: ReactPointerEvent<HTMLButtonElement>) {
    if (drag?.kind !== 'move') return;
    const at = point(event);
    const x = placed(at.x - drag.offsetX);
    const y = placed(at.y - drag.offsetY);
    const box = boxOf(graph, drag.id);
    const moved = drag.moved || (box !== undefined && (Math.abs(x - box.x) >= GRID || Math.abs(y - box.y) >= GRID));
    // Moving another box closes the open one, so the boxes it pushed aside go back under the pointer's drop.
    if (moved && !drag.moved && selection !== null && !('box' in selection && selection.box === drag.id)) onSelect(null);
    setDrag({ ...drag, x, y, moved });
  }

  function onHeadUp(box: Box) {
    if (drag?.kind === 'move' && drag.moved) {
      onChange(changeBox(graph, box.id, { x: drag.x, y: drag.y }));
      suppressClick.current = true;
    }
    setDrag(null);
  }

  function onHeadClick(box: Box) {
    if (suppressClick.current) {
      suppressClick.current = false;
      return;
    }
    if (linking !== null) {
      setLinking(null);
      if (linking !== box.id) line(linking, box.id);
      return;
    }
    const picked = selection !== null && 'box' in selection && selection.box === box.id;
    onSelect(picked ? null : { box: box.id });
  }

  function onHeadKey(event: KeyboardEvent<HTMLButtonElement>, box: Box) {
    if (disabled) return;
    const steps: Record<string, [number, number]> = {
      ArrowLeft: [-GRID, 0], ArrowRight: [GRID, 0], ArrowUp: [0, -GRID], ArrowDown: [0, GRID],
    };
    const step = steps[event.key];
    if (step) {
      event.preventDefault();
      onChange(changeBox(graph, box.id, { x: placed(box.x + step[0]), y: placed(box.y + step[1]) }));
    } else if (event.key === 'Delete' || event.key === 'Backspace') {
      event.preventDefault();
      askRemove(box.id);
    } else if ((event.key === 'l' || event.key === 'L') && !event.metaKey && !event.ctrlKey && !event.altKey && box.kind !== 'SAVE') {
      // A line from a keyboard: L here, then Enter on the box it goes to.
      event.preventDefault();
      onSelect(null);
      setLinking(box.id);
    }
  }

  // Drawing a line from a right dot.
  function onPortDown(event: ReactPointerEvent<HTMLButtonElement>, box: Box) {
    if (event.button !== 0 || disabled) return;
    event.stopPropagation();
    event.currentTarget.setPointerCapture?.(event.pointerId);
    const at = point(event);
    setDrag({ kind: 'connect', from: box.id, x: at.x, y: at.y });
  }

  function onPortMove(event: ReactPointerEvent<HTMLButtonElement>) {
    if (drag?.kind !== 'connect') return;
    const at = point(event);
    setDrag({ ...drag, x: at.x, y: at.y });
  }

  function onPortUp(event: ReactPointerEvent<HTMLButtonElement>) {
    if (drag?.kind !== 'connect') return;
    const target = document.elementFromPoint?.(event.clientX, event.clientY)?.closest<HTMLElement>('[data-box]');
    const from = drag.from;
    setDrag(null);
    if (target?.dataset.box) line(from, target.dataset.box);
  }

  const connecting = drag?.kind === 'connect' ? boxOf(graph, drag.from) : linking !== null ? boxOf(graph, linking) : undefined;
  const isSelectedLine = (each: Line) => selection !== null && 'line' in selection
    && selection.line.from === each.from && selection.line.to === each.to;
  const pickedBox = selection && 'box' in selection ? boxOf(shown, selection.box) : undefined;
  const pickedLine = selection && 'line' in selection ? selection.line : undefined;
  const leaving = removing !== null ? boxOf(shown, removing) : undefined;
  const after = adding?.from === 'box' ? boxOf(graph, adding.after) : undefined;
  const menu = adding && addChoices(graph, context, after, t);
  const menuLabel = after ? t('flows.add.after', { box: name(after) }) : t('flows.add');
  const empty = graph.boxes.length === 0;
  const view = run?.view;

  function lineCardStyle() {
    const from = pickedLine && boxOf(shown, pickedLine.from);
    const to = pickedLine && boxOf(shown, pickedLine.to);
    if (!from || !to) return {};
    const out = outPort(from, width(from));
    return { left: (out.x + inPort(to).x) / 2 - 40, top: (out.y + inPort(to).y) / 2 + 16 };
  }

  return (
    <div ref={root} className={agentOpen ? 'flow-build agent-open' : 'flow-build'}>
      <div className="board-area">
        {!empty && !run && !disabled && (
          <div className="board-corner">
            <button type="button" className="btn" data-add-opener aria-haspopup="dialog" aria-expanded={adding?.from === 'corner'}
              disabled={disabled} onClick={() => (adding ? closeAdd() : openAdd({ from: 'corner' }))}>
              <Icon name="plus" size={18} /> {t('flows.add')}
            </button>
            {menu && adding?.from === 'corner' && (
              <FlowAddMenu {...menu} label={menuLabel} onPick={pick} onClose={closeAdd} />
            )}
          </div>
        )}
        <div className="board-wrap">
          <div ref={board} className="board" style={{ width: size.width, '--board-height': `${size.height}px` } as CSSProperties}
            onPointerDown={(event) => { if (event.target === event.currentTarget) { onSelect(null); setLinking(null); } }}
            onKeyDown={(event) => { if (event.key === 'Escape' && linking !== null) { event.stopPropagation(); setLinking(null); } }}>
            <svg className="board-lines" width="100%" height="100%">
              {shown.lines.map((each) => {
                const from = boxOf(shown, each.from);
                const to = boxOf(shown, each.to);
                if (!from || !to) return null;
                const d = curve(outPort(from, width(from)), inPort(to));
                if (view) {
                  return <path key={`${each.from}>${each.to}`} aria-hidden="true" className={`line run-${linePaint(view, each.from, each.to)}`} d={d} />;
                }
                return (
                  <g key={`${each.from}>${each.to}`} role="button" tabIndex={0}
                    aria-label={t('flows.line.label', { from: name(from), to: name(to) })} onClick={() => onSelect({ line: each })}
                    onKeyDown={(event) => { if (event.key === 'Enter' || event.key === ' ') { event.preventDefault(); onSelect({ line: each }); } }}>
                    <path className="line-hit" d={d} />
                    <path className={isSelectedLine(each) ? 'line on' : 'line'} d={d} />
                  </g>
                );
              })}
              {drag?.kind === 'connect' && connecting && (
                <path aria-hidden="true" className="line drawing" d={curve(outPort(boxOf(shown, connecting.id) ?? connecting, width(connecting)), drag)} />
              )}
            </svg>
            {view && run && shown.boxes.map((box) => {
              const text = boxText(box, context, t);
              const state = stateOf(view, box.id);
              return (
                <div key={box.id} data-box={box.id}
                  className={`fbox ${box.kind.toLowerCase()} run-${state.toLowerCase().replace('_', '-')}${run.lit === box.id ? ' lit' : ''}`}
                  style={{ left: box.x, top: box.y, width: BOX_WIDTH }}>
                  {box.kind !== 'SOURCE' && <span className="port in" aria-hidden="true" />}
                  <button type="button" className="fbox-head" aria-pressed={run.only === box.id}
                    aria-label={t('flows.box.label', { kind: text.kind, title: text.title })}
                    onClick={() => run.onPick(box.id)}>
                    <span className="k">{text.kind}</span>
                    <b>{text.title}</b>
                    <small>{text.sub || ' '}</small>
                  </button>
                  {box.kind !== 'SAVE' && <span className="port out" aria-hidden="true" />}
                  <p className="fbox-state">
                    {state === 'RUNNING' && <span className="fbox-pulse" aria-hidden="true" />}
                    {run.note(box.id)}
                  </p>
                  {state === 'ASKING' && run.onCheck && (
                    <button type="button" className="btn primary fbox-check" onClick={() => run.onCheck?.(box.id)}
                      aria-label={t('flows.gate.checkIt.label', { gate: text.title })}>
                      {t('flows.gate.checkIt')}
                    </button>
                  )}
                </div>
              );
            })}
            {!run && shown.boxes.map((box) => {
              const text = boxText(box, context, t);
              const target = connecting && box.kind !== 'SOURCE' ? (refusal(graph, connecting, box) ? 'no' : 'ok') : '';
              const picked = pickedBox?.id === box.id;
              const leadsNowhere = box.kind !== 'SAVE' && !graph.lines.some((each) => each.from === box.id);
              return (
                <div key={box.id} data-box={box.id}
                  className={`fbox ${box.kind.toLowerCase()}${picked ? ' on open' : ''}${flagged.has(box.id) ? ' flagged' : ''}`}
                  style={{ left: box.x, top: box.y, width: width(box) }}>
                  {box.kind !== 'SOURCE' && <span className={`port in ${target}`} aria-hidden="true" />}
                  <button type="button" className="fbox-head" aria-expanded={picked} aria-haspopup="dialog"
                    aria-label={t('flows.box.label', { kind: text.kind, title: text.title })}
                    aria-describedby={keysId}
                    onPointerDown={(event) => onHeadDown(event, box)} onPointerMove={onHeadMove}
                    onPointerUp={() => onHeadUp(box)} onPointerCancel={() => setDrag(null)}
                    onClick={() => onHeadClick(box)} onKeyDown={(event) => onHeadKey(event, box)}>
                    <span className="k">{text.kind}</span>
                    <b>{text.title}</b>
                    <small>{text.sub || ' '}</small>
                  </button>
                  {flagged.has(box.id) && <span className="fbox-flag"><Icon name="alert" size={14} /></span>}
                  {!disabled && (
                    <button type="button" className="fbox-remove" aria-label={t('flows.remove.button', { box: name(box) })}
                      title={t('flows.remove.button', { box: name(box) })} onClick={() => askRemove(box.id)}>
                      <Icon name="trash" size={14} />
                    </button>
                  )}
                  {box.kind !== 'SAVE' && (
                    <button type="button" className="port out" tabIndex={-1}
                      aria-label={t('flows.box.dot', { box: text.title })}
                      onPointerDown={(event) => onPortDown(event, box)} onPointerMove={onPortMove} onPointerUp={onPortUp}
                      onPointerCancel={() => setDrag(null)} />
                  )}
                  {(leadsNowhere || picked) && box.kind !== 'SAVE' && !disabled && (
                    <button type="button" className="fbox-plus" style={{ left: width(box) + PLUS_GAP, top: PORT_Y - 18 }}
                      data-add-opener aria-haspopup="dialog" aria-expanded={adding?.from === 'box' && adding.after === box.id}
                      aria-label={t('flows.add.after', { box: name(box) })}
                      onClick={() => (adding ? closeAdd() : openAdd({ from: 'box', after: box.id }))}>
                      <Icon name="plus" size={18} />
                    </button>
                  )}
                  {order && !picked && (
                    <p className={order.has(box.id) ? 'fbox-order' : 'fbox-order never'}>
                      {orderText(box, order.get(box.id), (id) => name(boxOf(graph, id)), t)}
                    </p>
                  )}
                  {picked && (
                    <BoxCard graph={graph} selection={{ box: box.id }} context={context} storage={storage} disabled={disabled}
                      inline onChange={onChange} onClose={closeCard} onRemove={askRemove}
                      onOpenAgent={(boxId, agentId) => { setAdding(null); setAgentOpen({ box: boxId, agentId, version: box.agent?.version ?? 0 }); }} />
                  )}
                </div>
              );
            })}
            {menu && after && (
              <FlowAddMenu {...menu} label={menuLabel} onPick={pick} onClose={closeAdd}
                style={{ left: (boxOf(shown, after.id) ?? after).x + width(after) + PLUS_GAP, top: after.y + PORT_Y + 26 }} />
            )}
            {pickedLine && (
              <BoxCard graph={graph} selection={{ line: pickedLine }} context={context} storage={storage} disabled={disabled}
                style={lineCardStyle()} onChange={onChange} onClose={closeCard}
                onRemove={askRemove} />
            )}
            {linking !== null && connecting && (
              <p className="flow-linking" role="status" style={{ left: (boxOf(shown, connecting.id) ?? connecting).x, top: connecting.y - 48 }}>
                {t('flows.linking', { box: name(connecting) })}
              </p>
            )}
            {leaving && (
              <RemoveBoxConfirm name={name(leaving)} kind={leaving.kind} style={{ left: leaving.x, top: leaving.y + CONFIRM_TOP }}
                lines={graph.lines.filter((each) => each.from === leaving.id || each.to === leaving.id).length}
                onRemove={() => remove(leaving)} onKeep={keep} />
            )}
          </div>
        </div>
        {empty && (
          <div className="board-center">
            <div className="board-center-add">
              <button type="button" className="big-add" data-add-opener aria-haspopup="dialog" aria-expanded={adding?.from === 'center'}
                disabled={disabled} onClick={() => (adding ? closeAdd() : openAdd({ from: 'center' }))}>
                <span className="big-add-plus" aria-hidden="true"><Icon name="plus" size={34} /></span>
                <b>{t('flows.add')}</b>
                <span>{t('flows.board.empty')}</span>
              </button>
              {menu && adding?.from === 'center' && (
                <FlowAddMenu {...menu} label={menuLabel} onPick={pick} onClose={closeAdd} />
              )}
            </div>
          </div>
        )}
      </div>
      {!empty && !run && <p id={keysId} className="board-hint">{t('flows.board.hint')}</p>}
      {agentOpen && (
        <FlowAgent agentId={agentOpen.agentId} version={agentOpen.version} name={context.agents.find((each) => each.id === agentOpen.agentId)?.name ?? ''}
          box={() => board.current?.querySelector<HTMLElement>(`[data-box="${CSS.escape(agentOpen.box)}"]`) ?? null}
          onClose={() => {
            const opener = board.current?.querySelector<HTMLElement>(`[data-box="${CSS.escape(agentOpen.box)}"] [data-open-agent]`);
            setAgentOpen(null);
            onAgentClosed?.();
            opener?.focus();
          }} />
      )}
    </div>
  );
}
