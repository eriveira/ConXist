import { useEffect, useId, useRef } from 'react';
import { Icon } from '../../components/Icon';
import { byteSize, folderOf, type TugaFileChange } from '../../domain/tuga';
import { useLanguage, useT } from '../../i18n/i18n';
import { STORAGE_HREF } from '../../navigation';

/** Stands for the path in a message, so the path shows as code wherever the language puts it. */
const MARK = '\u0000';

function withPath(message: string, path: string) {
  const [before, after = ''] = message.split(MARK);
  return <>{before}<code>{path}</code>{after}</>;
}

/** Where a proposed change stands: asked, being made, made, turned down, or refused when pressed. */
export type ChangeState =
  | { status: 'asking' } | { status: 'busy' } | { status: 'done' } | { status: 'declined' }
  | { status: 'failed'; problem: string };

/**
 * A file Tuga proposes to write or delete (ADR 0041), shown in the chat with the path and the whole text. Nothing
 * changes until the person presses Write it or Delete it; then ConXist checks it again and makes it.
 *
 * The chat's log announces new items, so the card itself is kept quiet and a short line says what Tuga asks: the whole
 * text is never read out on its own. After a press, the buttons go and focus moves to the line that replaces them.
 */
export function TugaChangeCard({ change, state, flagged, onAnswer, onOpenStorage }: {
  change: TugaFileChange; state: ChangeState; flagged: boolean; onAnswer: (make: boolean) => void;
  onOpenStorage: () => void;
}) {
  const t = useT();
  const language = useLanguage();
  const title = useId();
  const answered = useRef<HTMLParagraphElement>(null);
  const deleting = change.tool === 'delete_file';
  const folder = folderOf(change.path) || t('tuga.change.top');
  const settled = state.status === 'done' || state.status === 'declined';
  useEffect(() => { if (settled) answered.current?.focus(); }, [settled]);

  if (state.status === 'done') {
    return (
      <p ref={answered} className="tuga-done" tabIndex={-1}>
        <Icon name="check" size={16} />
        <span>
          {t(deleting ? 'tuga.change.deleted' : 'tuga.change.written', { path: change.path })}
          {!deleting && <>{' · '}<a href={STORAGE_HREF} onClick={onOpenStorage}>{t('tuga.change.open')}</a></>}
        </span>
      </p>
    );
  }
  if (state.status === 'declined') {
    return (
      <p ref={answered} className="tuga-says note" tabIndex={-1}>
        <Icon name="info" size={16} /> {t(deleting ? 'tuga.change.kept' : 'tuga.change.notWritten', { path: change.path })}
      </p>
    );
  }
  const busy = state.status === 'busy';
  const heading = t(deleting ? 'tuga.change.delete' : change.replaces ? 'tuga.change.replace' : 'tuga.change.write',
    { path: MARK });
  return (
    <>
      <p className="sr-only">{heading.replace(MARK, change.path)}</p>
      <div className={`tuga-change${deleting ? ' delete' : ''}`} role="group" aria-labelledby={title}
        aria-busy={busy || undefined} aria-live="off">
        <b id={title}>{withPath(heading, change.path)}</b>
        {flagged && (
          <span className="tuga-change-warn"><Icon name="alert" size={14} /> {t('tuga.change.flagged')}</span>
        )}
        {deleting ? (
          <span className="tuga-change-warn"><Icon name="alert" size={14} /> {t('tuga.change.undo')}</span>
        ) : (<>
          <span className="tuga-change-meta">
            {t(change.replaces ? 'tuga.change.replaces' : 'tuga.change.new', {
              size: new Intl.NumberFormat(language).format(byteSize(change.text ?? '')), folder,
            })}
          </span>
          <pre className="tuga-change-text" role="region" tabIndex={0}
            aria-label={t('tuga.change.text', { path: change.path })}>{change.text}</pre>
          {change.replaces && <span className="tuga-change-warn"><Icon name="alert" size={14} /> {t('tuga.change.undo')}</span>}
        </>)}
        {state.status === 'failed' && (
          <p className="tuga-change-problem" role="alert"><Icon name="alert" size={14} /> {state.problem}</p>
        )}
        <span className="tuga-change-actions">
          <button type="button" className="btn sm" aria-disabled={busy || undefined}
            onClick={() => { if (!busy) onAnswer(false); }}>
            {t(deleting ? 'tuga.change.keep' : 'tuga.change.dont')}
          </button>
          <button type="button" className="btn sm primary" aria-disabled={busy || undefined}
            onClick={() => { if (!busy) onAnswer(true); }}>
            {busy ? t(deleting ? 'tuga.change.deleting' : 'tuga.change.making')
              : t(deleting ? 'tuga.change.doDelete' : 'tuga.change.doWrite')}
          </button>
        </span>
      </div>
    </>
  );
}
