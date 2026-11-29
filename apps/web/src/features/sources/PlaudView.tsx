import { useCallback, useEffect, useId, useState } from 'react';
import { api } from '../../api/client';
import { Icon } from '../../components/Icon';
import type { McpServer } from '../../domain/mcps';
import { byDay, minutes, type PlaudMeeting } from '../../domain/plaud';
import { clock as timeOfDay } from '../../domain/time';
import { useLanguage, useT, type Translate } from '../../i18n/i18n';
import { problemMessage } from '../../i18n/problems';
import { mcpHref } from '../../navigation';
import { PlaudMeeting as MeetingView } from './PlaudMeeting';

type Load =
  | { state: 'loading' }
  | { state: 'failed'; problem: string }
  | { state: 'ready'; meetings: PlaudMeeting[]; page: number; more: boolean; older: 'idle' | 'loading' | string };

/**
 * Plaud's view (ADR 0029): the person's meetings, newest first and grouped by day, read live from Plaud, with the open
 * one beside them (below on a phone); the newest opens first. Nothing is kept; titles and text are shown as plain text.
 */
export function PlaudView({ server }: { server: McpServer }) {
  const t = useT();
  const language = useLanguage();
  const filterId = useId();
  const [load, setLoad] = useState<Load>({ state: 'loading' });
  const [query, setQuery] = useState('');
  const [picked, setPicked] = useState<PlaudMeeting | null>(null);

  const first = useCallback(() => {
    let current = true;
    setLoad({ state: 'loading' });
    api.plaudMeetings(server.id, 1)
      .then((page) => { if (current) setLoad({ state: 'ready', meetings: page.meetings, page: 1, more: page.more, older: 'idle' }); })
      .catch((error: unknown) => { if (current) setLoad({ state: 'failed', problem: problemMessage(error, t) }); });
    return () => { current = false; };
  }, [server.id, t]);

  useEffect(() => first(), [first]);

  async function older() {
    if (load.state !== 'ready') return;
    const next = load.page + 1;
    setLoad({ ...load, older: 'loading' });
    try {
      const page = await api.plaudMeetings(server.id, next);
      setLoad((current) => current.state !== 'ready' ? current : {
        state: 'ready', page: next, more: page.more, older: 'idle',
        // A meeting recorded meanwhile shifts the pages by one: keep each meeting once.
        meetings: [...current.meetings, ...page.meetings.filter((m) => !current.meetings.some((had) => had.id === m.id))],
      });
    } catch (error) {
      setLoad((current) => current.state === 'ready' ? { ...current, older: problemMessage(error, t) } : current);
    }
  }

  const toolbar = (
    <div className="toolbar start">
      <label className="search" htmlFor={filterId}>
        <span className="sr-only">{t('plaud.filter')}</span>
        <Icon name="search" size={16} />
        <input id={filterId} type="search" value={query} placeholder={t('plaud.filter')} maxLength={200}
          disabled={load.state !== 'ready'} onChange={(event) => setQuery(event.target.value)} />
      </label>
      <button type="button" className="btn sm" onClick={first} disabled={load.state === 'loading'}>
        <Icon name="sync" size={16} /> {t('plaud.refresh')}
      </button>
    </div>
  );

  if (load.state === 'loading') {
    return (
      <>
        {toolbar}
        <div className="list" aria-busy="true">
          <p className="sr-only" role="status">{t('plaud.loading')}</p>
          {[0, 1, 2, 3].map((row) => <div key={row} className="skel" />)}
        </div>
      </>
    );
  }
  if (load.state === 'failed') {
    return (
      <>
        {toolbar}
        <div className="alert error" role="alert">
          <Icon name="alert" size={18} /><span className="grow">{load.problem}</span>
          <button type="button" className="btn sm" onClick={first}>{t('plaud.retry')}</button>
          <a className="btn sm" href={mcpHref(server.id)}>{t('plaud.settings')}</a>
        </div>
      </>
    );
  }
  if (load.meetings.length === 0) {
    return <>{toolbar}<div className="state"><h2>{t('plaud.empty')}</h2></div></>;
  }

  const needle = query.trim().toLocaleLowerCase();
  const shown = needle ? load.meetings.filter((meeting) => meeting.title.toLocaleLowerCase().includes(needle)) : load.meetings;
  const open = picked && load.meetings.some((meeting) => meeting.id === picked.id) ? picked : load.meetings[0];
  return (
    <>
      {toolbar}
      <div className="plaud-split">
        <div className="plaud-list">
          {shown.length === 0 ? (
            <div className="state"><h2>{t('plaud.noMatch')}</h2>
              <button type="button" className="btn" onClick={() => setQuery('')}>{t('meetings.clearSearch')}</button>
            </div>
          ) : (
            <div className="list">
              {byDay(shown, new Date()).map((day) => (
                <section key={day.key} aria-labelledby={`${filterId}-${day.key}`}>
                  <h2 id={`${filterId}-${day.key}`} className="group-h">{dayLabel(day.group, day.date, language, t)}</h2>
                  <ul>
                    {day.meetings.map((meeting) => (
                      <li key={meeting.id}>
                        <button type="button" className="row" aria-current={open.id === meeting.id ? 'true' : undefined}
                          onClick={() => setPicked(meeting)}>
                          <span className="t">{meeting.title || t('plaud.untitled')}</span>
                          <span className="m">
                            {meeting.recordedAt && <span>{timeOfDay(meeting.recordedAt, language)}</span>}
                            {minutes(meeting.durationMillis) && <span>{t('plaud.minutes', { count: minutes(meeting.durationMillis) ?? 0 })}</span>}
                          </span>
                        </button>
                      </li>
                    ))}
                  </ul>
                </section>
              ))}
            </div>
          )}
          {load.more && (
            <p className="more-row">
              <button type="button" className="btn" onClick={() => void older()} disabled={load.older === 'loading'}>
                {load.older === 'loading' ? t('plaud.loadingOlder') : t('plaud.older')}
              </button>
            </p>
          )}
          {load.older !== 'idle' && load.older !== 'loading' && <p className="alert error" role="alert"><Icon name="alert" size={18} /> {load.older}</p>}
        </div>
        <MeetingView key={open.id} server={server} meeting={open} />
      </div>
    </>
  );
}

function dayLabel(group: string, date: Date | null, language: string, t: Translate): string {
  if (group === 'today') return t('plaud.today');
  if (group === 'yesterday') return t('plaud.yesterday');
  if (!date) return t('plaud.undated');
  return new Intl.DateTimeFormat(language, {
    weekday: 'short', day: 'numeric', month: 'short',
    year: date.getFullYear() === new Date().getFullYear() ? undefined : 'numeric',
  }).format(date);
}
