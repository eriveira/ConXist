import { Fragment } from 'react';
import { type AnswerPart, citationsOf, type KnowledgeAnswer, type KnowledgePassage, rangeOf } from '../../domain/knowledge';
import { useLanguage, useT } from '../../i18n/i18n';
import type { MessageKey } from '../../i18n/messages';
import { sourceHref } from '../../navigation';

/** One question and its answer: the text with numbered citations, then the passages they point to. */
export function AnswerView({ question, answer, index }: { question: string; answer: KnowledgeAnswer; index: number }) {
  const t = useT();
  const passageId = (number: number) => `kn-${index}-p${number}`;
  return (
    <article className="kn-answer" aria-label={question}>
      <h2 className="kn-question">{question}</h2>
      {answer.passages.length === 0 && <p className="muted">{t('knowledge.answer.none')}</p>}
      {answer.answer && (
        <div className="kn-text">
          {answer.answer.split(/\n+/).filter((line) => line.trim()).map((line, row) => (
            <p key={row}>
              {glued(citationsOf(line, answer.passages.length)).map((part, at) => 'cite' in part
                ? (
                  <span key={at} className="kn-glued">
                    {part.before}
                    {part.cite.map((number) => (
                      <a key={number} className="kn-cite" href={`#${passageId(number)}`}
                        onClick={(event) => { event.preventDefault(); document.getElementById(passageId(number))?.focus(); }}
                        aria-label={t('knowledge.answer.cite', { number })}>{number}</a>
                    ))}
                    {part.after}
                  </span>
                )
                : <Fragment key={at}>{part.text}</Fragment>)}
            </p>
          ))}
        </div>
      )}
      {answer.outcome !== 'ANSWERED' && (
        <p className="alert warn" role="alert">{t(`knowledge.outcome.${answer.outcome}` as MessageKey)}</p>
      )}
      {answer.requestsFound.map((found, at) => (
        <p key={at} className="alert warn">{t('knowledge.found', { request: found.request, foundIn: found.foundIn })}</p>
      ))}
      {answer.passages.length > 0 && (
        <section className="kn-from" aria-label={t('knowledge.answer.from')}>
          <h3>{t('knowledge.answer.from')}</h3>
          <ol>
            {answer.passages.map((passage, at) => (
              <PassageItem key={at} id={passageId(at + 1)} number={at + 1} passage={passage} />
            ))}
          </ol>
        </section>
      )}
    </article>
  );
}

function PassageItem({ id, number, passage }: { id: string; number: number; passage: KnowledgePassage }) {
  const language = useLanguage();
  const day = passage.recordedAt
    ? new Intl.DateTimeFormat(language, { day: 'numeric', month: 'short', year: 'numeric' }).format(new Date(passage.recordedAt))
    : '';
  const where = [day, rangeOf(passage)].filter(Boolean).join(' · ');
  return (
    <li id={id} tabIndex={-1}>
      <span className="kn-n" aria-hidden="true">{number}</span>
      <div>
        <a href={sourceHref(passage.sourceId)}><b>{passage.title}</b></a>
        {where && <small> · {where}</small>}
        <p>{passage.text}</p>
      </div>
    </li>
  );
}

type Glued = { text: string } | { cite: number[]; before: string; after: string };

/** Citations side by side, with the punctuation right after them, stay on one line with it. */
function glued(parts: AnswerPart[]): Glued[] {
  const out: Glued[] = [];
  for (const part of parts) {
    const last = out.at(-1);
    if ('cite' in part) {
      if (last && 'cite' in last && last.after === '') {
        last.cite.push(part.cite);
      } else {
        // The word before a citation stays on its line, so a number never starts a line alone.
        let before = '';
        if (last && 'text' in last) {
          const word = /\S+\s*$/.exec(last.text)?.[0] ?? '';
          last.text = last.text.slice(0, last.text.length - word.length);
          before = word;
        }
        out.push({ cite: [part.cite], before, after: '' });
      }
    } else if (last && 'cite' in last && last.after === '') {
      const punctuation = /^[.,;:!?)\]]+/.exec(part.text)?.[0] ?? '';
      last.after = punctuation;
      if (part.text.length > punctuation.length) out.push({ text: part.text.slice(punctuation.length) });
    } else {
      out.push(part);
    }
  }
  return out;
}
