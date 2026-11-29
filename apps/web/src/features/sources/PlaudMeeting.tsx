import { type KeyboardEvent, useCallback, useEffect, useId, useState } from 'react';
import { api } from '../../api/client';
import { Icon } from '../../components/Icon';
import type { McpServer } from '../../domain/mcps';
import { minutes, type PlaudLine, type PlaudMeeting as Meeting, type PlaudNote, timestamp } from '../../domain/plaud';
import { dateTime } from '../../domain/time';
import { useLanguage, useT } from '../../i18n/i18n';
import { problemMessage } from '../../i18n/problems';

type Notes = { state: 'loading' } | { state: 'failed'; problem: string } | { state: 'ready'; notes: PlaudNote[] };
type Transcript =
  | { state: 'loading' }
  | { state: 'failed'; problem: string }
  | { state: 'transcribing' }
  | { state: 'ready'; lines: PlaudLine[]; next: string | null; more: 'idle' | 'loading' | string };
type Tab = 'summary' | 'transcript';
const TABS: Tab[] = ['summary', 'transcript'];

/**
 * One Plaud meeting beside the list (ADR 0030): its summary and its transcript in tabs, each asked of Plaud when the
 * meeting opens. Plaud's text is customer data: shown as plain text, never as markup, and never kept.
 */
export function PlaudMeeting({ server, meeting }: { server: McpServer; meeting: Meeting }) {
  const t = useT();
  const language = useLanguage();
  const ids = useId();
  const [tab, setTab] = useState<Tab>('summary');
  const [notes, setNotes] = useState<Notes>({ state: 'loading' });
  const [transcript, setTranscript] = useState<Transcript>({ state: 'loading' });

  const readNotes = useCallback(() => {
    let current = true;
    setNotes({ state: 'loading' });
    api.plaudNotes(server.id, meeting.id)
      .then((found) => { if (current) setNotes({ state: 'ready', notes: found }); })
      .catch((error: unknown) => { if (current) setNotes({ state: 'failed', problem: problemMessage(error, t) }); });
    return () => { current = false; };
  }, [server.id, meeting.id, t]);

  const readTranscript = useCallback(() => {
    let current = true;
    setTranscript({ state: 'loading' });
    api.plaudTranscript(server.id, meeting.id, null)
      .then((page) => {
        if (!current) return;
        setTranscript(page.ready ? { state: 'ready', lines: page.lines, next: page.next, more: 'idle' } : { state: 'transcribing' });
      })
      .catch((error: unknown) => { if (current) setTranscript({ state: 'failed', problem: problemMessage(error, t) }); });
    return () => { current = false; };
  }, [server.id, meeting.id, t]);

  useEffect(() => readNotes(), [readNotes]);
  useEffect(() => readTranscript(), [readTranscript]);

  async function moreLines() {
    if (transcript.state !== 'ready' || !transcript.next) return;
    const cursor = transcript.next;
    setTranscript({ ...transcript, more: 'loading' });
    try {
      const page = await api.plaudTranscript(server.id, meeting.id, cursor);
      setTranscript((current) => current.state !== 'ready' ? current
        : { state: 'ready', lines: [...current.lines, ...page.lines], next: page.next, more: 'idle' });
    } catch (error) {
      setTranscript((current) => current.state === 'ready' ? { ...current, more: problemMessage(error, t) } : current);
    }
  }

  const onTabKey = (event: KeyboardEvent<HTMLButtonElement>) => {
    const at = TABS.indexOf(tab);
    const moves: Record<string, number> = { ArrowRight: (at + 1) % TABS.length, ArrowLeft: (at + TABS.length - 1) % TABS.length, Home: 0, End: TABS.length - 1 };
    if (!(event.key in moves)) return;
    event.preventDefault();
    const next = TABS[moves[event.key]];
    setTab(next);
    document.getElementById(`${ids}-${next}`)?.focus();
  };

  const length = minutes(meeting.durationMillis);
  const speakers = transcript.state === 'ready' ? [...new Set(transcript.lines.map((line) => line.speaker).filter(Boolean))] : [];
  const dot = (speaker: string) => <span className={`dot s${speakers.indexOf(speaker) % 3}`} aria-hidden="true" />;
  const facts = [
    meeting.recordedAt && dateTime(meeting.recordedAt, language),
    length && t('plaud.minutes', { count: length }),
    speakers.length > 0 && speakers.join(', '),
  ].filter(Boolean);
  const title = meeting.title || t('plaud.untitled');

  return (
    <article className="plaud-meeting" aria-labelledby={`${ids}-title`}>
      <h2 id={`${ids}-title`}>{title}</h2>
      {facts.length > 0 && <p className="muted small">{facts.join(' · ')}</p>}
      <div className="tabs" role="tablist" aria-label={title}>
        {TABS.map((id) => (
          <button key={id} id={`${ids}-${id}`} type="button" role="tab" className="tab" aria-selected={tab === id}
            aria-controls={`${ids}-panel`} tabIndex={tab === id ? 0 : -1} onClick={() => setTab(id)} onKeyDown={onTabKey}>
            {t(id === 'summary' ? 'plaud.summary' : 'plaud.transcript')}
          </button>
        ))}
      </div>
      <div id={`${ids}-panel`} role="tabpanel" aria-labelledby={`${ids}-${tab}`} className="plaud-tab"
        aria-busy={(tab === 'summary' ? notes : transcript).state === 'loading'}>
        {tab === 'summary' && (
          <>
            {notes.state === 'loading' && <p className="muted" role="status"><Icon name="sync" size={16} /> {t('plaud.reading')}</p>}
            {notes.state === 'failed' && <Failed problem={notes.problem} onRetry={readNotes} />}
            {notes.state === 'ready' && (notes.notes.length === 0 ? <p className="muted">{t('plaud.noNotes')}</p>
              : notes.notes.map((note, index) => (
                <div key={index}>
                  {notes.notes.length > 1 && note.title && <h3 className="pnote-title">{note.title}</h3>}
                  <div className="psummary plain">{note.text}</div>
                </div>
              )))}
          </>
        )}
        {tab === 'transcript' && (
          <>
            {transcript.state === 'loading' && <p className="muted" role="status"><Icon name="sync" size={16} /> {t('plaud.reading')}</p>}
            {transcript.state === 'failed' && <Failed problem={transcript.problem} onRetry={readTranscript} />}
            {transcript.state === 'transcribing' && <p className="muted">{t('plaud.transcribing')}</p>}
            {transcript.state === 'ready' && (transcript.lines.length === 0 ? <p className="muted">{t('plaud.noLines')}</p> : (
              <>
                <ol className="transcript">
                  {transcript.lines.map((line, index) => (
                    <li key={index} className="tline">
                      <span className="ts">{timestamp(line.startMillis)}</span>
                      <span className="who">{dot(line.speaker)}{line.speaker || t('plaud.unknownSpeaker')}</span>
                      <span className="txt">{line.text}</span>
                    </li>
                  ))}
                </ol>
                {transcript.next && (
                  <p className="more-row">
                    <button type="button" className="btn sm" onClick={() => void moreLines()} disabled={transcript.more === 'loading'}>
                      {transcript.more === 'loading' ? t('plaud.reading') : t('plaud.moreLines')}
                    </button>
                  </p>
                )}
                {transcript.more !== 'idle' && transcript.more !== 'loading' && (
                  <p className="alert error" role="alert"><Icon name="alert" size={18} /> {transcript.more}</p>
                )}
              </>
            ))}
          </>
        )}
        <p className="muted small">{t('plaud.plain')}</p>
      </div>
    </article>
  );
}

function Failed({ problem, onRetry }: { problem: string; onRetry: () => void }) {
  const t = useT();
  return (
    <p className="alert error" role="alert">
      <Icon name="alert" size={18} /><span className="grow">{problem}</span>
      <button type="button" className="btn sm" onClick={onRetry}>{t('plaud.retry')}</button>
    </p>
  );
}
