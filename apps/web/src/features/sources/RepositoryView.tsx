import { type KeyboardEvent, useCallback, useEffect, useId, useState } from 'react';
import { api } from '../../api/client';
import { Icon } from '../../components/Icon';
import { Select } from '../../components/Select';
import type { McpServer } from '../../domain/mcps';
import { type Commit, headline, type Repositories } from '../../domain/repositories';
import { dateTime } from '../../domain/time';
import { useLanguage, useT } from '../../i18n/i18n';
import { problemMessage } from '../../i18n/problems';
import { mcpHref } from '../../navigation';
import { RepositoryCode } from './RepositoryCode';
import { RepositoryPulls } from './RepositoryPulls';

type Load = { state: 'loading' } | { state: 'failed'; problem: string } | { state: 'ready'; found: Repositories };
type Tab = 'code' | 'pulls' | 'commits';
const TABS: Tab[] = ['code', 'pulls', 'commits'];

/**
 * A repository connection's view (ADR 0053): the repositories its owner gave ConXist, one at a time, with its branch,
 * and tabs for the code, the pull requests and the commits, read live. Nothing is kept; whatever a repository holds is
 * shown as plain text and never followed.
 */
export function RepositoryView({ server }: { server: McpServer }) {
  const t = useT();
  const ids = useId();
  const [load, setLoad] = useState<Load>({ state: 'loading' });
  const [repo, setRepo] = useState('');
  const [branches, setBranches] = useState<string[]>([]);
  const [branch, setBranch] = useState('');
  const [tab, setTab] = useState<Tab>('code');

  const first = useCallback(() => {
    let current = true;
    setLoad({ state: 'loading' });
    api.repositories(server.id)
      .then((found) => {
        if (!current) return;
        setLoad({ state: 'ready', found });
        const start = found.repositories[0];
        if (start) { setRepo(start.fullName); setBranch(start.defaultBranch); }
      })
      .catch((error: unknown) => { if (current) setLoad({ state: 'failed', problem: problemMessage(error, t) }); });
    return () => { current = false; };
  }, [server.id, t]);

  useEffect(() => first(), [first]);

  useEffect(() => {
    if (!repo) return undefined;
    let current = true;
    api.repoBranches(server.id, repo)
      .then((found) => { if (current) setBranches(found); })
      .catch(() => { if (current) setBranches([]); });
    return () => { current = false; };
  }, [server.id, repo]);

  function pickRepo(fullName: string) {
    if (load.state !== 'ready') return;
    setRepo(fullName);
    setBranch(load.found.repositories.find((one) => one.fullName === fullName)?.defaultBranch ?? '');
    setBranches([]);
  }

  function onTabKey(event: KeyboardEvent<HTMLButtonElement>) {
    const at = TABS.indexOf(tab);
    const next = event.key === 'ArrowRight' ? TABS[(at + 1) % TABS.length]
      : event.key === 'ArrowLeft' ? TABS[(at + TABS.length - 1) % TABS.length] : null;
    if (!next) return;
    event.preventDefault();
    setTab(next);
    document.getElementById(`${ids}-${next}`)?.focus();
  }

  if (load.state === 'loading') {
    return <div className="list" aria-busy="true"><p className="sr-only" role="status">{t('repo.loading')}</p>{[0, 1, 2].map((row) => <div key={row} className="skel" />)}</div>;
  }
  if (load.state === 'failed') {
    return (
      <div className="alert error" role="alert">
        <Icon name="alert" size={18} /><span className="grow">{load.problem}</span>
        <button type="button" className="btn sm" onClick={first}>{t('plaud.retry')}</button>
        <a className="btn sm" href={mcpHref(server.id)}>{t('plaud.settings')}</a>
      </div>
    );
  }
  const choose = (
    <a className="btn sm ghost" href={load.found.chooseAddress} target="_blank" rel="noopener noreferrer">
      {t('repo.choose')} <Icon name="chevron" size={16} />
    </a>
  );
  if (load.found.repositories.length === 0) {
    return <div className="state"><h3>{t('repo.none')}</h3><p className="muted">{t('repo.noneLead')}</p>{choose}</div>;
  }

  const branchOptions = (branches.includes(branch) || !branch ? branches : [branch, ...branches])
    .map((name) => ({ value: name, label: name }));
  return (
    <>
      <div className="toolbar start repo-bar">
        <Select aria-label={t('repo.repository')} value={repo} onChange={pickRepo}
          options={load.found.repositories.map((one) => ({ value: one.fullName, label: one.fullName }))} />
        <Select aria-label={t('repo.branch')} value={branch} onChange={setBranch} options={branchOptions}
          disabled={branchOptions.length === 0} />
        {choose}
      </div>
      <div className="tabs" role="tablist" aria-label={repo}>
        {TABS.map((id) => (
          <button key={id} id={`${ids}-${id}`} type="button" role="tab" className="tab" aria-selected={tab === id}
            aria-controls={`${ids}-panel`} tabIndex={tab === id ? 0 : -1} onClick={() => setTab(id)} onKeyDown={onTabKey}>
            {t(`repo.tab.${id}`)}
          </button>
        ))}
      </div>
      <div id={`${ids}-panel`} role="tabpanel" aria-labelledby={`${ids}-${tab}`} className="repo-tab">
        {tab === 'code' && <RepositoryCode key={`${repo}@${branch}`} server={server} repo={repo} branch={branch} />}
        {tab === 'pulls' && <RepositoryPulls key={repo} server={server} repo={repo} />}
        {tab === 'commits' && <RepositoryCommits key={`${repo}@${branch}`} server={server} repo={repo} branch={branch} />}
      </div>
      <p className="muted small">{t('repo.plain')}</p>
    </>
  );
}

type Commits = { state: 'loading' } | { state: 'failed'; problem: string } | { state: 'ready'; commits: Commit[] };

function RepositoryCommits({ server, repo, branch }: { server: McpServer; repo: string; branch: string }) {
  const t = useT();
  const language = useLanguage();
  const [load, setLoad] = useState<Commits>({ state: 'loading' });

  const read = useCallback(() => {
    let current = true;
    setLoad({ state: 'loading' });
    api.repoCommits(server.id, repo, branch)
      .then((commits) => { if (current) setLoad({ state: 'ready', commits }); })
      .catch((error: unknown) => { if (current) setLoad({ state: 'failed', problem: problemMessage(error, t) }); });
    return () => { current = false; };
  }, [server.id, repo, branch, t]);

  useEffect(() => read(), [read]);

  if (load.state === 'loading') return <p className="muted" role="status"><Icon name="sync" size={16} /> {t('repo.reading')}</p>;
  if (load.state === 'failed') return <RepoFailed problem={load.problem} onRetry={read} />;
  if (load.commits.length === 0) return <p className="muted">{t('repo.noCommits')}</p>;
  return (
    <ul className="list repo-rows">
      {load.commits.map((commit) => (
        <li key={commit.sha} className="row static">
          <span className="t">{headline(commit.message)}</span>
          <span className="m">
            <code>{commit.sha.slice(0, 7)}</code>
            {commit.author && <span>{commit.author}</span>}
            {commit.date && <span>{dateTime(commit.date, language)}</span>}
          </span>
        </li>
      ))}
    </ul>
  );
}

export function RepoFailed({ problem, onRetry }: { problem: string; onRetry: () => void }) {
  const t = useT();
  return (
    <p className="alert error" role="alert">
      <Icon name="alert" size={18} /><span className="grow">{problem}</span>
      <button type="button" className="btn sm" onClick={onRetry}>{t('plaud.retry')}</button>
    </p>
  );
}
