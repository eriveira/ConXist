import { useCallback, useEffect, useState } from 'react';
import { repositoryApi } from '../../api/repositories';
import { Icon } from '../../components/Icon';
import type { McpServer } from '../../domain/mcps';
import { diffLine, type PullSummary, type PullView } from '../../domain/repositories';
import { dateTime } from '../../domain/time';
import { useLanguage, useT } from '../../i18n/i18n';
import { knownText, problemMessage } from '../../i18n/problems';
import { RepoFailed } from './RepoFailed';

type List = { state: 'loading' } | { state: 'failed'; problem: string } | { state: 'ready'; pulls: PullSummary[] };
type Open = { state: 'none' } | { state: 'loading'; number: number } | { state: 'failed'; number: number; problem: string } | { state: 'ready'; view: PullView };

/**
 * A repository's pull requests (ADR 0055), open or closed, with the picked one beside them: what it says, its branches,
 * and its changes as a diff. Read only: nothing here approves, merges or comments.
 */
export function RepositoryPulls({ server, repo }: { server: McpServer; repo: string }) {
  const t = useT();
  const language = useLanguage();
  const [showOpen, setShowOpen] = useState(true);
  const [list, setList] = useState<List>({ state: 'loading' });
  const [open, setOpen] = useState<Open>({ state: 'none' });

  const read = useCallback(() => {
    let current = true;
    setList({ state: 'loading' });
    repositoryApi.pulls(server.id, repo, showOpen)
      .then((pulls) => { if (current) setList({ state: 'ready', pulls }); })
      .catch((error: unknown) => { if (current) setList({ state: 'failed', problem: problemMessage(error, t) }); });
    return () => { current = false; };
  }, [server.id, repo, showOpen, t]);

  useEffect(() => read(), [read]);

  async function pick(number: number) {
    setOpen({ state: 'loading', number });
    try {
      const view = await repositoryApi.pull(server.id, repo, number);
      // A slower answer for a pull request picked before never replaces the one picked last.
      setOpen((now) => now.state === 'loading' && now.number === number ? { state: 'ready', view } : now);
    } catch (error) {
      setOpen((now) => now.state === 'loading' && now.number === number
        ? { state: 'failed', number, problem: problemMessage(error, t) } : now);
    }
  }

  const openNumber = open.state === 'ready' ? open.view.pull.number : open.state === 'none' ? 0 : open.number;
  return (
    <>
      <div className="toolbar start pick-bar" role="group" aria-label={t('repo.pullsShown')}>
        <button type="button" className="chip" aria-pressed={showOpen} onClick={() => setShowOpen(true)}>{t('repo.open')}</button>
        <button type="button" className="chip" aria-pressed={!showOpen} onClick={() => setShowOpen(false)}>{t('repo.closed')}</button>
      </div>
      <div className="plaud-split">
        <div className="plaud-list">
          {list.state === 'loading' && <p className="muted" role="status"><Icon name="sync" size={16} /> {t('repo.reading')}</p>}
          {list.state === 'failed' && <RepoFailed problem={list.problem} onRetry={read} />}
          {list.state === 'ready' && (list.pulls.length === 0 ? <p className="muted">{t(showOpen ? 'repo.noOpen' : 'repo.noClosed')}</p> : (
            <ul className="list">
              {list.pulls.map((pull) => (
                <li key={pull.number}>
                  <button type="button" className="row" aria-current={openNumber === pull.number ? 'true' : undefined}
                    onClick={() => void pick(pull.number)}>
                    <span className="t">{pull.title || t('repo.untitled')}</span>
                    <span className="m">
                      <span>#{pull.number}</span>
                      {pull.author && <span>{pull.author}</span>}
                      <span>{knownText(`repo.state.${pull.state}`, 'repo.state.open', t)}</span>
                    </span>
                  </button>
                </li>
              ))}
            </ul>
          ))}
        </div>
        <article className="plaud-meeting" aria-live="polite">
          {open.state === 'none' && <p className="muted">{t('repo.pickPull')}</p>}
          {open.state === 'loading' && <p className="muted" role="status"><Icon name="sync" size={16} /> {t('repo.reading')}</p>}
          {open.state === 'failed' && <p className="alert error" role="alert"><Icon name="alert" size={18} /> {open.problem}</p>}
          {open.state === 'ready' && (
            <>
              <h3>#{open.view.pull.number} {open.view.pull.title}</h3>
              <p className="muted small">
                {[knownText(`repo.state.${open.view.pull.state}`, 'repo.state.open', t),
                  open.view.pull.author && t('repo.by', { name: open.view.pull.author }),
                  open.view.pull.into && t('repo.into', { into: open.view.pull.into, from: open.view.pull.from }),
                  t('repo.changes', { files: open.view.pull.changedFiles, added: open.view.pull.additions, removed: open.view.pull.deletions }),
                  open.view.pull.updatedAt && dateTime(open.view.pull.updatedAt, language)].filter(Boolean).join(' · ')}
              </p>
              {open.view.pull.body && <div className="psummary plain">{open.view.pull.body}</div>}
              {open.view.diff ? (
                <pre className="repo-text repo-diff" aria-label={t('repo.diff')}>
                  {open.view.diff.split('\n').map((line, index) => <span key={index} className={`dl ${diffLine(line)}`}>{line}{'\n'}</span>)}
                </pre>
              ) : <p className="muted">{t('repo.noDiff')}</p>}
            </>
          )}
        </article>
      </div>
    </>
  );
}
