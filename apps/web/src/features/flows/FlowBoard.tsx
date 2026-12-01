import { useId, useRef, useState, type KeyboardEvent, type PointerEvent as ReactPointerEvent } from 'react';
import { Icon } from '../../components/Icon';
import {
  type Box, type BoxKind, type FlowGraph, type Line, type StartOn, START_ONS, BOX_WIDTH, GRID, MAX_BOXES, addBox, boxOf,
  canvasSize, changeBox, connect, curve, freeSpot, inPort, newBox, nextBoxId, outPort, placed, refusal, removeBox,
  startSettings,
} from '../../domain/flows';
import { useT } from '../../i18n/i18n';
import type { MessageKey } from '../../i18n/messages';
import { boxName, boxText, type FlowContext } from './flowText';

/** What is picked on the canvas: a box, a line, or nothing (the flow's own details show then). */
export type Selection = { box: string } | { line: Line } | null;

/** A block in the palette: what kind of box it adds and how it starts. */
export type PaletteItem =
  | { kind: 'START'; on: StartOn }
  | { kind: 'AGENT'; agentId: string; version: number; name: string }
  | { kind: 'SAVE' };

interface FlowBoardProps {
  graph: FlowGraph;
  context: FlowContext;
  /** Boxes with something to fix, outlined on the canvas. */
  flagged: ReadonlySet<string>;
  selection: Selection;
  onSelect: (selection: Selection) => void;
  onChange: (graph: FlowGraph, notice?: string) => void;
  /** A line or a box the canvas refused, said in the person's language. */
  onRefused: (message: string) => void;
}

type Drag =
  | { kind: 'move'; id: string; offsetX: number; offsetY: number; x: number; y: number; moved: boolean }
  | { kind: 'connect'; from: string; x: number; y: number }
  | { kind: 'palette'; item: PaletteItem; startX: number; startY: number; clientX: number; clientY: number; moved: boolean };

/** How far the pointer must go before a press becomes a drag. */
const DRAG_START = 5;
/** Where a box dragged in lands, from the pointer: a little in, so the pointer stays on its head. */
const DROP_OFFSET = { x: 24, y: 20 };

/**
 * The canvas (ADR 0043, as planned in November): blocks on the left are dragged onto it, or added with Enter; a box's
 * right dot is dragged to another box's left dot to connect them; a box or a line is clicked to set it up. A line that
 * can't work is refused with the reason. From a keyboard, a box moves with the arrow keys, Delete removes it, and the
 * panel connects it.
 */
export function FlowBoard({ graph, context, flagged, selection, onSelect, onChange, onRefused }: FlowBoardProps) {
  const t = useT();
  const board = useRef<HTMLDivElement>(null);
  const wrap = useRef<HTMLDivElement>(null);
  const [drag, setDrag] = useState<Drag | null>(null);
  const suppressClick = useRef(false);
  const keysId = useId();
  const size = canvasSize(graph);

  const selectedBox = selection && 'box' in selection ? boxOf(graph, selection.box) : undefined;
  const shown = drag?.kind === 'move' && drag.moved ? changeBox(graph, drag.id, { x: drag.x, y: drag.y }) : graph;

  function point(event: { clientX: number; clientY: number }) {
    const rect = board.current?.getBoundingClientRect();
    return { x: event.clientX - (rect?.left ?? 0), y: event.clientY - (rect?.top ?? 0) };
  }

  function add(item: PaletteItem, at?: { x: number; y: number }) {
    if (graph.boxes.length >= MAX_BOXES) {
      onRefused(t('flows.refused.tooMany', { count: MAX_BOXES }));
      return;
    }
    const spot = at ?? freeSpot(graph, selectedBox);
    const id = nextBoxId(graph);
    const box = item.kind === 'START' ? newBox(id, 'START', spot.x, spot.y, { start: startSettings(item.on) })
      : item.kind === 'AGENT' ? newBox(id, 'AGENT', spot.x, spot.y, { agent: { agentId: item.agentId, version: item.version } })
        : newBox(id, 'SAVE', spot.x, spot.y);
    const next = addBox(graph, box);
    onChange(next, t('flows.added', { box: boxName(box, context, t) }));
    onSelect({ box: id });
  }

  function line(from: string, to: string) {
    const next = connect(graph, from, to);
    if (typeof next === 'string') {
      onRefused(t(`flows.line.${next}` as MessageKey));
      return;
    }
    onChange(next, t('flows.connected', {
      from: boxName(boxOf(graph, from), context, t), to: boxName(boxOf(graph, to), context, t),
    }));
  }

  // Moving a box by its head.
  function onHeadDown(event: ReactPointerEvent<HTMLButtonElement>, box: Box) {
    if (event.button !== 0) return;
    const at = point(event);
    event.currentTarget.setPointerCapture?.(event.pointerId);
    setDrag({ kind: 'move', id: box.id, offsetX: at.x - box.x, offsetY: at.y - box.y, x: box.x, y: box.y, moved: false });
  }

  function onHeadMove(event: ReactPointerEvent<HTMLButtonElement>) {
    if (drag?.kind !== 'move') return;
    const at = point(event);
    const x = placed(at.x - drag.offsetX);
    const y = placed(at.y - drag.offsetY);
    const box = boxOf(graph, drag.id);
    const moved = drag.moved || (box !== undefined && (Math.abs(x - box.x) >= GRID || Math.abs(y - box.y) >= GRID));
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
    onSelect({ box: box.id });
  }

  function onHeadKey(event: KeyboardEvent<HTMLButtonElement>, box: Box) {
    const steps: Record<string, [number, number]> = {
      ArrowLeft: [-GRID, 0], ArrowRight: [GRID, 0], ArrowUp: [0, -GRID], ArrowDown: [0, GRID],
    };
    const step = steps[event.key];
    if (step) {
      event.preventDefault();
      onChange(changeBox(graph, box.id, { x: placed(box.x + step[0]), y: placed(box.y + step[1]) }));
    } else if (event.key === 'Delete' || event.key === 'Backspace') {
      event.preventDefault();
      onChange(removeBox(graph, box.id), t('flows.removed', { box: boxName(box, context, t) }));
      onSelect(null);
    }
  }

  // Drawing a line from a right dot.
  function onPortDown(event: ReactPointerEvent<HTMLButtonElement>, box: Box) {
    if (event.button !== 0) return;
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

  // Dragging a block in from the palette.
  function onPaletteDown(event: ReactPointerEvent<HTMLButtonElement>, item: PaletteItem) {
    if (event.button !== 0) return;
    event.currentTarget.setPointerCapture?.(event.pointerId);
    setDrag({ kind: 'palette', item, startX: event.clientX, startY: event.clientY, clientX: event.clientX, clientY: event.clientY, moved: false });
  }

  function onPaletteMove(event: ReactPointerEvent<HTMLButtonElement>) {
    if (drag?.kind !== 'palette') return;
    const moved = drag.moved || Math.abs(event.clientX - drag.startX) + Math.abs(event.clientY - drag.startY) > DRAG_START;
    setDrag({ ...drag, clientX: event.clientX, clientY: event.clientY, moved });
  }

  function onPaletteUp(event: ReactPointerEvent<HTMLButtonElement>) {
    if (drag?.kind !== 'palette') return;
    const { item, moved } = drag;
    setDrag(null);
    if (!moved) return;
    suppressClick.current = true;
    const area = wrap.current?.getBoundingClientRect();
    if (area && event.clientX >= area.left && event.clientX <= area.right && event.clientY >= area.top && event.clientY <= area.bottom) {
      const at = point(event);
      add(item, { x: placed(at.x - DROP_OFFSET.x), y: placed(at.y - DROP_OFFSET.y) });
    }
  }

  function onPaletteClick(item: PaletteItem) {
    if (suppressClick.current) {
      suppressClick.current = false;
      return;
    }
    add(item);
  }

  const agents = context.agents.filter((agent) => agent.status === 'ACTIVE' && agent.publishedVersion > 0);
  const unpublished = context.agents.filter((agent) => agent.status === 'ACTIVE' && agent.publishedVersion === 0).length;
  const paletteButton = (item: PaletteItem, key: string, title: string, sub: string, tone: BoxKind) => (
    <button key={key} type="button" className={`pal ${tone.toLowerCase()}`}
      onPointerDown={(event) => onPaletteDown(event, item)} onPointerMove={onPaletteMove} onPointerUp={onPaletteUp}
      onPointerCancel={() => setDrag(null)} onClick={() => onPaletteClick(item)}>
      <b>{title}</b><span>{sub}</span>
    </button>
  );

  const connecting = drag?.kind === 'connect' ? boxOf(graph, drag.from) : undefined;
  const isSelectedLine = (each: Line) => selection !== null && 'line' in selection
    && selection.line.from === each.from && selection.line.to === each.to;

  return (
    <div className="flow-build">
      <aside className="palette" aria-label={t('flows.palette')}>
        <h2>{t('flows.palette.starts')}</h2>
        {START_ONS.map((on) => paletteButton({ kind: 'START', on }, on, t(`flows.start.${on}` as MessageKey),
          t(`flows.palette.sub.${on}` as MessageKey), 'START'))}
        <h2>{t('flows.palette.agents')}</h2>
        {agents.map((agent) => paletteButton({ kind: 'AGENT', agentId: agent.id, version: agent.publishedVersion, name: agent.name },
          agent.id, agent.name, t('flows.palette.live', { version: agent.publishedVersion }), 'AGENT'))}
        {agents.length === 0 && <p className="pal-note">{t('flows.palette.noAgents')}</p>}
        {unpublished > 0 && <p className="pal-note">{t('flows.palette.unpublished', { count: unpublished })}</p>}
        <h2>{t('flows.palette.ends')}</h2>
        {paletteButton({ kind: 'SAVE' }, 'save', t('flows.box.saveTitle'), t('flows.palette.saveSub'), 'SAVE')}
      </aside>
      <div ref={wrap} className="board-wrap" tabIndex={-1}>
        <div ref={board} className="board" style={{ width: size.width, height: size.height }}
          onPointerDown={(event) => { if (event.target === event.currentTarget) onSelect(null); }}>
          <svg className="board-lines" width={size.width} height={size.height} aria-hidden="true">
            {shown.lines.map((each) => {
              const from = boxOf(shown, each.from);
              const to = boxOf(shown, each.to);
              if (!from || !to) return null;
              const d = curve(outPort(from), inPort(to));
              return (
                <g key={`${each.from}>${each.to}`} onClick={() => onSelect({ line: each })}>
                  <path className="line-hit" d={d} />
                  <path className={isSelectedLine(each) ? 'line on' : 'line'} d={d} />
                </g>
              );
            })}
            {drag?.kind === 'connect' && connecting && <path className="line drawing" d={curve(outPort(connecting), drag)} />}
          </svg>
          {shown.boxes.map((box) => {
            const text = boxText(box, context, t);
            const target = connecting && box.kind !== 'START'
              ? (refusal(graph, connecting, box) ? 'no' : 'ok') : '';
            const picked = selection !== null && 'box' in selection && selection.box === box.id;
            return (
              <div key={box.id} data-box={box.id}
                className={`fbox ${box.kind.toLowerCase()}${picked ? ' on' : ''}${flagged.has(box.id) ? ' flagged' : ''}`}
                style={{ left: box.x, top: box.y, width: BOX_WIDTH }}>
                {box.kind !== 'START' && <span className={`port in ${target}`} aria-hidden="true" />}
                <button type="button" className="fbox-head" aria-pressed={picked}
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
                {box.kind !== 'SAVE' && (
                  <button type="button" className="port out" tabIndex={-1}
                    aria-label={t('flows.box.dot', { box: text.title })}
                    onPointerDown={(event) => onPortDown(event, box)} onPointerMove={onPortMove} onPointerUp={onPortUp}
                    onPointerCancel={() => setDrag(null)} />
                )}
              </div>
            );
          })}
          {graph.boxes.length === 0 && <p className="board-empty">{t('flows.board.empty')}</p>}
        </div>
        {drag?.kind === 'palette' && drag.moved && (
          <div className="pal-ghost" style={{ left: drag.clientX - DROP_OFFSET.x, top: drag.clientY - DROP_OFFSET.y }} aria-hidden="true">
            {drag.item.kind === 'AGENT' ? drag.item.name : drag.item.kind === 'START' ? t(`flows.start.${drag.item.on}` as MessageKey) : t('flows.box.saveTitle')}
          </div>
        )}
      </div>
      <p id={keysId} className="board-hint">{t('flows.board.hint')}</p>
    </div>
  );
}
