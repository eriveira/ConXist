import { type FormEvent, useEffect, useId, useRef, useState } from 'react';
import { api, requestWorkspace } from '../../api/client';
import { knowledgeApi } from '../../api/knowledge';
import { Icon } from '../../components/Icon';
import {
  type KnowledgeAnswer, type KnowledgeSourceStatus, rememberQuestion, recentQuestions,
} from '../../domain/knowledge';
import type { CapturedDocument } from '../../domain/model';
import { useLanguage, useT } from '../../i18n/i18n';
import { problemMessage } from '../../i18n/problems';
import { settingsHref, sourceHref, SOURCES_HREF } from '../../navigation';
import { AnswerView } from './AnswerView';
import { IndexingToast } from './IndexingToast';
import { useKnowledgeStatus } from './useKnowledgeStatus';

/** The most a question may hold, as the API keeps it. */
const MAX_QUESTION = 1000;
const LATEST = 5;

type Asked = { question: string; answer: KnowledgeAnswer };

/**
 * Knowledge (ADR 0070, owner 2026-12-16): an inviting place to find what was said and ask business questions of the
 * workspace's meetings. A question gets an answer written from the passages search found, each cited by number; a
 * follow-up carries on the same conversation, which is kept only on this page. How the index stands shows only as a
 * pop-up, when there is something to say.
 */
export function KnowledgePage() {
  const t = useT();
  const { state, reload } = useKnowledgeStatus();
  const workspaceId = requestWorkspace() ?? '';
  const [recent, setRecent] = useState(() => recentQuestions(workspaceId));
  const [conversation, setConversation] = useState<Asked[]>([]);
  const [draft, setDraft] = useState('');
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);
  const asking = useRef<AbortController | null>(null);
  const field = useRef<HTMLInputElement>(null);
  const ids = { title: useId(), field: useId() };

  useEffect(() => () => asking.current?.abort(), []);

  async function ask(question: string) {
    const asked = question.trim();
    if (!asked || busy) return;
    setBusy(true);
    setProblem(null);
    const controller = new AbortController();
    asking.current = controller;
    const earlier = conversation.flatMap((turn) => [
      { fromPerson: true, text: turn.question },
      ...(turn.answer.answer ? [{ fromPerson: false, text: turn.answer.answer }] : []),
    ]);
    try {
      const answer = await knowledgeApi.ask(asked, earlier, controller.signal);
      setConversation((current) => [...current, { question: asked, answer }]);
      setRecent(rememberQuestion(workspaceId, asked));
      setDraft('');
    } catch (error) {
      if (controller.signal.aborted) return;
      setProblem(t('knowledge.error', { problem: problemMessage(error, t) }));
    } finally {
      if (asking.current === controller) {
        asking.current = null;
        setBusy(false);
      }
    }
  }

  function submit(event: FormEvent) {
    event.preventDefault();
    void ask(draft);
  }

  function newQuestion() {
    asking.current?.abort();
    asking.current = null;
    setBusy(false);
    setConversation([]);
    setProblem(null);
    setDraft('');
    field.current?.focus();
  }

  const status = state.status === 'ready' ? state.value : null;
  const answering = conversation.length > 0;
  const askBox = (
    <form className="kn-ask" onSubmit={submit} role="search">
      <label htmlFor={ids.field} className="sr-only">
        {answering ? t('knowledge.followup.label') : t('knowledge.ask.label')}
      </label>
      <Icon name="search" />
      <input ref={field} id={ids.field} type="text" value={draft} maxLength={MAX_QUESTION} autoComplete="off"
        placeholder={answering ? t('knowledge.followup.placeholder') : t('knowledge.ask.placeholder')}
        onChange={(event) => setDraft(event.target.value)} readOnly={busy} />
      <button type="submit" className="btn primary" disabled={!busy && !draft.trim()} aria-disabled={busy || undefined}>
        {t('knowledge.ask')}
      </button>
    </form>
  );

  return (
    <section className="page kn-page" aria-labelledby={ids.title}>
      <div className={answering ? 'kn-hero small' : 'kn-hero'}>
        <div className="kn-hero-h">
          <h1 id={ids.title}>{t('knowledge.title')}</h1>
          {answering && (
            <button type="button" className="btn" onClick={newQuestion}>
              <Icon name="plus" size={16} /> {t('knowledge.answer.new')}
            </button>
          )}
        </div>
        {status && !status.ready ? <NoKey /> : !answering && askBox}
        {!answering && recent.length > 0 && status?.ready && (
          <div className="kn-recent" role="group" aria-label={t('knowledge.recent')}>
            {recent.map((question) => (
              <button key={question} type="button" className="chip" disabled={busy}
                onClick={() => { setDraft(question); void ask(question); }}>{question}</button>
            ))}
          </div>
        )}
      </div>

      {answering && (
        <div className="kn-conversation">
          {conversation.map((turn, index) => (
            <AnswerView key={index} index={index} question={turn.question} answer={turn.answer} />
          ))}
        </div>
      )}
      {busy && <p className="kn-busy" role="status"><span className="spin" aria-hidden="true" /> {t('knowledge.asking')}</p>}
      {problem && <p className="alert error" role="alert"><Icon name="alert" /> {problem}</p>}
      {answering && status?.ready && askBox}

      {!answering && state.status === 'loading' && (
        <p className="page-state" role="status"><Icon name="sync" /> {t('knowledge.loading')}</p>
      )}
      {!answering && state.status === 'error' && (
        <p className="alert error" role="alert">
          <Icon name="alert" /> <span className="grow">{t('knowledge.loadError')}</span>
          <button type="button" className="link" onClick={reload}>{t('knowledge.retry')}</button>
        </p>
      )}
      {!answering && status && <Overview sources={status.sources} />}
      {status && <IndexingToast status={status} />}
    </section>
  );
}

function NoKey() {
  const t = useT();
  return (
    <div className="kn-empty">
      <h2>{t('knowledge.noKey.title')}</h2>
      <a className="btn primary" href={settingsHref('llm')}>{t('knowledge.noKey.open')}</a>
    </div>
  );
}

/** The sources searched and the latest meetings in them, so a person sees what they can ask about. */
function Overview({ sources }: { sources: KnowledgeSourceStatus[] }) {
  const t = useT();
  const language = useLanguage();
  const [latest, setLatest] = useState<CapturedDocument[] | null>(null);
  const key = sources.filter((source) => source.searched).map((source) => source.sourceId).join(',');

  useEffect(() => {
    let current = true;
    const ids = key ? key.split(',') : [];
    Promise.all(ids.map((id) => api.documents(id).catch(() => [] as CapturedDocument[])))
      .then((lists) => {
        if (!current) return;
        const when = (document: CapturedDocument) => document.recordedAt ?? document.capturedAt;
        setLatest(lists.flat().filter((document) => document.origin === 'RECORDING')
          .sort((a, b) => when(b).localeCompare(when(a))).slice(0, LATEST));
      });
    return () => { current = false; };
  }, [key]);

  if (sources.length === 0) {
    return (
      <div className="kn-empty">
        <p>{t('knowledge.sources.empty')}</p>
        <a className="btn" href={SOURCES_HREF}>{t('knowledge.sources.open')}</a>
      </div>
    );
  }
  const day = (iso: string) => new Intl.DateTimeFormat(language, { day: 'numeric', month: 'short' }).format(new Date(iso));
  const names = new Map(sources.map((source) => [source.sourceId, source.name]));
  return (
    <div className="kn-grid">
      <section aria-labelledby="kn-sources">
        <h2 id="kn-sources" className="kn-h">{t('knowledge.sources')}</h2>
        <ul className="kn-cards">
          {sources.map((source) => (
            <li key={source.sourceId}>
              <a className="kn-card" href={sourceHref(source.sourceId)}>
                <Icon name="mic" />
                <span className="grow">
                  <b>{source.name}</b>
                  <small>{source.searched ? t('knowledge.sources.meetings', { count: source.meetings })
                    : t('knowledge.sources.off')}</small>
                </span>
                <Icon name="chevron" size={16} />
              </a>
            </li>
          ))}
        </ul>
      </section>
      {latest && latest.length > 0 && (
        <section aria-labelledby="kn-latest">
          <h2 id="kn-latest" className="kn-h">{t('knowledge.latest')}</h2>
          <ul className="kn-list">
            {latest.map((meeting) => (
              <li key={meeting.id}>
                <a href={sourceHref(meeting.sourceId)}>
                  <b>{meeting.title}</b>
                  <small>{[day(meeting.recordedAt ?? meeting.capturedAt), names.get(meeting.sourceId)]
                    .filter(Boolean).join(' · ')}</small>
                </a>
              </li>
            ))}
          </ul>
        </section>
      )}
    </div>
  );
}
