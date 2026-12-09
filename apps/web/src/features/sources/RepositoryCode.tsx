import { useCallback, useEffect, useState } from 'react';
import { repositoryApi } from '../../api/repositories';
import { Icon } from '../../components/Icon';
import type { McpServer } from '../../domain/mcps';
import { crumbs, fileSize, parentOf, type RepoEntry, type RepoFile } from '../../domain/repositories';
import { useT } from '../../i18n/i18n';
import { problemMessage } from '../../i18n/problems';
import { RepoFailed } from './RepoFailed';

type Folder = { state: 'loading' } | { state: 'failed'; problem: string } | { state: 'ready'; entries: RepoEntry[] };
type File = { state: 'none' } | { state: 'loading'; path: string } | { state: 'failed'; path: string; problem: string } | { state: 'ready'; file: RepoFile };

/**
 * A repository's code on one branch (ADR 0053): a folder's files beside the open one, with the folders above it as a
 * path to go back up. A file is shown as plain text, never run or rendered.
 */
export function RepositoryCode({ server, repo, branch }: { server: McpServer; repo: string; branch: string }) {
  const t = useT();
  const [path, setPath] = useState('');
  const [folder, setFolder] = useState<Folder>({ state: 'loading' });
  const [file, setFile] = useState<File>({ state: 'none' });

  const readFolder = useCallback(() => {
    let current = true;
    setFolder({ state: 'loading' });
    repositoryApi.folder(server.id, repo, branch, path)
      .then((entries) => { if (current) setFolder({ state: 'ready', entries }); })
      .catch((error: unknown) => { if (current) setFolder({ state: 'failed', problem: problemMessage(error, t) }); });
    return () => { current = false; };
  }, [server.id, repo, branch, path, t]);

  useEffect(() => readFolder(), [readFolder]);

  async function open(entry: RepoEntry) {
    if (entry.folder) { setPath(entry.path); setFile({ state: 'none' }); return; }
    setFile({ state: 'loading', path: entry.path });
    try {
      const found = await repositoryApi.file(server.id, repo, branch, entry.path);
      // A slower answer for a file picked before never replaces the one picked last.
      setFile((now) => now.state === 'loading' && now.path === entry.path ? { state: 'ready', file: found } : now);
    } catch (error) {
      setFile((now) => now.state === 'loading' && now.path === entry.path
        ? { state: 'failed', path: entry.path, problem: problemMessage(error, t) } : now);
    }
  }

  const openPath = file.state === 'ready' ? file.file.path : file.state === 'none' ? '' : file.path;
  return (
    <>
      <nav className="crumbs repo-crumbs" aria-label={t('repo.path')}>
        {path ? <button type="button" className="link" onClick={() => setPath('')}>{repo.split('/')[1]}</button>
          : <span aria-current="page">{repo.split('/')[1]}</span>}
        {crumbs(path).map((crumb) => (
          <span key={crumb.path}>
            {' / '}
            {crumb.path === path ? <span aria-current="page">{crumb.name}</span>
              : <button type="button" className="link" onClick={() => setPath(crumb.path)}>{crumb.name}</button>}
          </span>
        ))}
      </nav>
      <div className="plaud-split">
        <div className="plaud-list">
          {folder.state === 'loading' && <p className="muted" role="status"><Icon name="sync" size={16} /> {t('repo.reading')}</p>}
          {folder.state === 'failed' && <RepoFailed problem={folder.problem} onRetry={readFolder} />}
          {folder.state === 'ready' && (folder.entries.length === 0 ? <p className="muted">{t('repo.emptyFolder')}</p> : (
            <ul className="list">
              {path && (
                <li><button type="button" className="row" onClick={() => setPath(parentOf(path))}>
                  <span className="t"><Icon name="back" size={16} /> {t('repo.up')}</span>
                </button></li>
              )}
              {folder.entries.map((entry) => (
                <li key={entry.path}>
                  <button type="button" className="row" aria-current={openPath === entry.path ? 'true' : undefined}
                    onClick={() => void open(entry)}>
                    <span className="t"><Icon name={entry.folder ? 'folder' : 'file'} size={16} /> {entry.name}</span>
                    {!entry.folder && <span className="m"><span>{fileSize(entry.size)}</span></span>}
                  </button>
                </li>
              ))}
            </ul>
          ))}
        </div>
        <article className="plaud-meeting" aria-live="polite">
          {file.state === 'none' && <p className="muted">{t('repo.pickFile')}</p>}
          {file.state !== 'none' && <h3>{file.state === 'ready' ? file.file.path : file.path}</h3>}
          {file.state === 'loading' && <p className="muted" role="status"><Icon name="sync" size={16} /> {t('repo.reading')}</p>}
          {file.state === 'failed' && <p className="alert error" role="alert"><Icon name="alert" size={18} /> {file.problem}</p>}
          {file.state === 'ready' && (file.file.text === null ? <p className="muted">{t('repo.notText')}</p>
            : <pre className="repo-text">{file.file.text}</pre>)}
        </article>
      </div>
    </>
  );
}
