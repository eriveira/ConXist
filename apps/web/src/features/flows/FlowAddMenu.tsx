import { Fragment, useEffect, useId, useRef, useState, type CSSProperties, type KeyboardEvent } from 'react';
import { Icon, type IconName } from '../../components/Icon';
import { type Box, type FlowGraph, NO_REPOSITORY, type SourceSettings, sameSource, sourceKey } from '../../domain/flows';
import { type Translate, useT } from '../../i18n/i18n';
import { McpLogo } from '../../components/McpParts';
import type { FlowContext } from './flowText';
import type { MessageKey } from '../../i18n/messages';

/** One thing the Add menu can put on the canvas. */
/** What a choice shows beside its name: the same mark as on the Sources page (ADR 0046). */
export type ChoiceMark = { icon: IconName } | { logo: string | null };

/** Where a source sits in the Sources group: its meetings, a code host's repositories, or files. */
export type SourceGroup = 'meetings' | 'repositories' | 'files';

export type AddChoice =
  | { kind: 'SOURCE'; key: string; source: SourceSettings; name: string; sub: string; mark: ChoiceMark; group: SourceGroup }
  | { kind: 'AGENT'; key: string; agentId: string; name: string; sub: string }
  | { kind: 'GATE'; key: string; name: string; sub: string }
  | { kind: 'SAVE'; key: string; name: string; sub: string };

export interface AddChoices {
  choices: AddChoice[];
  /** Why something the person may look for is not listed, such as no agents yet. */
  notes: string[];
}

const GROUPS = [
  { kind: 'SOURCE', heading: 'flows.add.sources', icon: 'sources' },
  { kind: 'AGENT', heading: 'flows.add.agents', icon: 'agents' },
  { kind: 'GATE', heading: 'flows.add.people', icon: 'check' },
  { kind: 'SAVE', heading: 'flows.add.ends', icon: 'download' },
] as const satisfies readonly { kind: AddChoice['kind']; heading: string; icon: IconName }[];

/**
 * What can be added, grouped as the menu shows it (owner, 2026-12-01; skills stay out): every source the Sources page
 * lists (ADR 0045), each once: the sources ConXist keeps, the connections read live and the folders of the storage
 * agents can read; active agents; a gate, where a person checks the answer (owner, 2026-12-07); and Save to
 * a folder. After a box, only what can follow it: no source, and a gate or Save to a folder only after an agent or a
 * gate.
 */
export function addChoices(graph: FlowGraph, context: FlowContext, after: Box | undefined, t: Translate): AddChoices {
  const choices: AddChoice[] = [];
  const notes: string[] = [];
  if (!after) {
    const sources = graph.boxes.flatMap((box) => (box.source ? [box.source] : []));
    const onCanvas = sources.filter((source) => !source.repository).map(sourceKey);
    context.sources.filter((source) => source.provider !== 'UPLOAD' && !onCanvas.includes(source.id)).forEach((source) => {
      choices.push({ kind: 'SOURCE', key: `s:${source.id}`, source: { sourceId: source.id, folder: null }, name: source.name,
        sub: t('flows.add.sourceSub'), mark: { icon: 'mic' }, group: 'meetings' });
    });
    (context.connections ?? []).filter((connection) => !onCanvas.includes(connection.id)).forEach((connection) => {
      choices.push({ kind: 'SOURCE', key: `c:${connection.id}`, source: { sourceId: null, folder: null, connectionId: connection.id },
        name: connection.name, sub: t('flows.add.liveSub'), mark: { logo: connection.icon }, group: 'meetings' });
    });
    // A repository is picked in its box (ADR 0068), so a code host is offered again until a box of it waits for one.
    (context.repositories ?? []).forEach((connection) => {
      const source = { sourceId: null, folder: null, connectionId: connection.id, repository: { ...NO_REPOSITORY } };
      if (sources.some((each) => sameSource(each, source))) return;
      choices.push({ kind: 'SOURCE', key: `r:${connection.id}`, source, name: connection.name,
        sub: connection.through ? t('flows.add.repositoryThrough', { name: connection.through }) : t('flows.add.repositorySub'), mark: { logo: connection.icon }, group: 'repositories' });
    });
    (context.readingFolders ?? []).filter(({ folder }) => !onCanvas.includes(folder)).forEach(({ folder, name }) => {
      choices.push({ kind: 'SOURCE', key: `f:${folder}`, source: { sourceId: null, folder }, name,
        sub: t('flows.add.folderSub'), mark: { icon: 'storage' }, group: 'files' });
    });
  }
  const agents = context.agents.filter((agent) => agent.status === 'ACTIVE');
  agents.forEach((agent) => {
    choices.push({ kind: 'AGENT', key: `a:${agent.id}`, agentId: agent.id, name: agent.name, sub: agent.purpose });
  });
  if (!after || after.kind === 'AGENT' || after.kind === 'GATE') {
    choices.push({ kind: 'GATE', key: 'gate', name: t('flows.add.gate'), sub: t('flows.add.gateSub') });
    choices.push({ kind: 'SAVE', key: 'save', name: t('flows.box.saveTitle'), sub: t('flows.add.saveSub') });
  }
  if (!choices.some((choice) => choice.kind === 'AGENT')) notes.push(t('flows.add.noAgents'));
  if (!after && !choices.some((choice) => choice.kind === 'SOURCE')) notes.push(t('flows.add.noSources'));
  return { choices, notes };
}

interface FlowAddMenuProps extends AddChoices {
  /** What the menu is for, such as "Add" or "Add after Meeting summarizer". */
  label: string;
  style?: CSSProperties;
  onPick: (choice: AddChoice) => void;
  /** Closes the menu; the opener takes focus back. */
  onClose: () => void;
}

/** The Add menu: a filter, then each group. Arrow keys move through it, Escape or a click outside closes it. */
export function FlowAddMenu({ choices, notes, label, style, onPick, onClose }: FlowAddMenuProps) {
  const t = useT();
  const root = useRef<HTMLDivElement>(null);
  const filterId = useId();
  const [filter, setFilter] = useState('');
  const query = filter.trim().toLocaleLowerCase();
  const shown = query ? choices.filter((choice) => `${choice.name} ${choice.sub}`.toLocaleLowerCase().includes(query)) : choices;

  useEffect(() => {
    root.current?.querySelector<HTMLElement>('input, .mitem')?.focus();
    const closeOnOutsideClick = (event: MouseEvent) => {
      // A press on the button that opened it toggles it there instead.
      const target = event.target as Element;
      if (!root.current?.contains(target) && !target.closest?.('[data-add-opener]')) onClose();
    };
    document.addEventListener('mousedown', closeOnOutsideClick);
    return () => document.removeEventListener('mousedown', closeOnOutsideClick);
  }, [onClose]);

  function onKeyDown(event: KeyboardEvent<HTMLDivElement>) {
    if (event.key === 'Escape') {
      event.stopPropagation();
      onClose();
      return;
    }
    if (event.key !== 'ArrowDown' && event.key !== 'ArrowUp') return;
    const items = [...(root.current?.querySelectorAll<HTMLElement>('input, .mitem') ?? [])];
    const at = items.indexOf(document.activeElement as HTMLElement);
    const next = items[(at + (event.key === 'ArrowDown' ? 1 : items.length - 1)) % items.length];
    if (next) {
      event.preventDefault();
      next.focus();
    }
  }

  return (
    <div ref={root} className="menu flow-add" role="dialog" aria-label={label} style={style} onKeyDown={onKeyDown}>
      {choices.length > 3 && (
        <>
          <label className="sr-only" htmlFor={filterId}>{t('flows.add.find')}</label>
          <input id={filterId} className="flow-add-find" type="search" value={filter} autoComplete="off"
            placeholder={t('flows.add.find')} onChange={(event) => setFilter(event.target.value)} />
        </>
      )}
      {GROUPS.map((group) => {
        const items = shown.filter((choice) => choice.kind === group.kind);
        if (items.length === 0) return null;
        const headingId = `${filterId}-${group.kind}`;
        // Meetings, repositories and files get their own heading once the sources are of more than one of them.
        const subheads = new Set(items.map((choice) => (choice.kind === 'SOURCE' ? choice.group : null))).size > 1;
        return (
          <div key={group.kind} role="group" aria-labelledby={headingId}>
            <div id={headingId} className="menu-h">{t(group.heading)}</div>
            {items.map((choice, at) => (
              <Fragment key={choice.key}>
              {choice.kind === 'SOURCE' && subheads && choice.group !== (items[at - 1] as typeof choice | undefined)?.group
                && <div className="menu-sub">{t(`flows.add.group.${choice.group}` as MessageKey)}</div>}
              <button type="button" className={`mitem ${choice.kind.toLowerCase()}`} onClick={() => onPick(choice)}>
                {choice.kind === 'SOURCE' && 'logo' in choice.mark
                  ? <McpLogo name={choice.name} icon={choice.mark.logo} size="sm" />
                  : (
                    <span className="flow-add-ic" aria-hidden="true">
                      <Icon name={choice.kind === 'SOURCE' && 'icon' in choice.mark ? choice.mark.icon : group.icon} size={16} />
                    </span>
                  )}
                <span className="mtext"><span className="mname">{choice.name}</span><span className="mdesc">{choice.sub}</span></span>
              </button>
              </Fragment>
            ))}
          </div>
        );
      })}
      {shown.length === 0 && <p className="muted menu-empty">{query ? t('flows.add.noMatch', { text: filter.trim() }) : t('flows.add.nothing')}</p>}
      {notes.length > 0 && !query && <div className="menu-foot">{notes.map((note) => <p key={note}>{note}</p>)}</div>}
    </div>
  );
}
