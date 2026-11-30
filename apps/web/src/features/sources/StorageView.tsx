import { useCallback, useEffect, useId, useRef, useState } from 'react';
import { api, ApiError } from '../../api/client';
import { Icon } from '../../components/Icon';
import {
  type StorageConnection, type StorageFileEntry, type StorageFolder, type StorageFolderEntry, crumbsOf, showsText, sizeOf,
} from '../../domain/storage';
import { dateTime } from '../../domain/time';
import { useLanguage, useT } from '../../i18n/i18n';
import { problemMessage } from '../../i18n/problems';
import { SOURCES_HREF, settingsHref, sourceHref } from '../../navigation';
import { StorageUploadDialog } from './StorageUploadDialog';

type Load =
  | { state: 'loading' }
  | { state: 'failed'; problem: string; gone: boolean }
  | { state: 'ready'; folder: StorageFolder; more: 'idle' | 'loading' | string };

interface StorageViewProps {
  storage: StorageConnection;
  /** Called after an upload, so the Sources list counts the new files. */
  onChanged: () => void;
}

/**
 * The workspace's storage, beside the Sources list (ADR 0036), at #/sources/storage: its own folder in the bucket, a
 * page at a time, with a source's folder named after the source. A file opens beside the list (below on a phone):
 * the text ConXist read for a source, else a text file's own text, as plain text; any file downloads. Files go up from
 * Upload or by dropping them on the list. Read live; nothing is kept.
 */
export function StorageView({ storage, onChanged }: StorageViewProps) {
  const t = useT();
  const language = useLanguage();
  const filterId = useId();
  const title = useRef<HTMLHeadingElement>(null);
  const [path, setPath] = useState('');
  const [load, setLoad] = useState<Load>({ state: 'loading' });
  const [query, setQuery] = useState('');
  const [picked, setPicked] = useState<StorageFileEntry | null>(null);
  const [upload, setUpload] = useState<File[] | null>(null);
  const [hot, setHot] = useState(false);
  const [notice, setNotice] = useState<string | null>(null);
  const noticeRef = useRef<HTMLParagraphElement>(null);

  const fetchFolder = useCallback((at: string) => {
    let current = true;
    setLoad({ state: 'loading' });
    api.storageFolder(at, null)
      .then((folder) => { if (current) setLoad({ state: 'ready', folder, more: 'idle' }); })
      .catch((error: unknown) => {
        if (current) setLoad({ state: 'failed', problem: problemMessage(error, t), gone: error instanceof ApiError && error.code === 'storage.not-found' });
      });
    return () => { current = false; };
  }, [t]);

  useEffect(() => fetchFolder(path), [fetchFolder, path]);
  useEffect(() => { title.current?.focus(); }, []);
  useEffect(() => { if (notice) noticeRef.current?.focus(); }, [notice]);

  function open(at: string) {
    setNotice(null);
    setPicked(null);
    setQuery('');
    setPath(at);
  }

  async function more() {
    if (load.state !== 'ready' || !load.folder.next) return;
    const { folder } = load;
    setLoad({ ...load, more: 'loading' });
    try {
      const page = await api.storageFolder(folder.path, folder.next);
      setLoad((current) => current.state !== 'ready' ? current : {
        state: 'ready', more: 'idle',
        folder: { ...page, folders: [...current.folder.folders, ...page.folders], files: [...current.folder.files, ...page.files] },
      });
    } catch (error) {
      setLoad((current) => current.state === 'ready' ? { ...current, more: problemMessage(error, t) } : current);
    }
  }

  const writable = load.state === 'ready' && load.folder.writable;
  const header = (
    <div className="explorer-h">
      <span className="storage-logo" aria-hidden="true"><Icon name="storage" size={18} /></span>
      <div className="grow">
        <h2 id="storage-title" ref={title} tabIndex={-1}>{storage.name}</h2>
        <p className="muted small">{t('storage.view.lead', { place: storage.place })}</p>
      </div>
      <a className="btn sm ghost" href={settingsHref('mcps')} aria-label={t('storage.view.settingsLabel')}>
        <Icon name="settings" size={16} /> {t('plaud.settings')}
      </a>
      <a className="btn sm" href={SOURCES_HREF}><Icon name="close" size={16} /> {t('explore.close')}</a>
    </div>
  );

  const crumbs = (
    <nav className="crumbs" aria-label={t('storage.view.where')}>
      <ol>
        <li>{path ? <button type="button" className="link" onClick={() => open('')}>{storage.place}</button>
          : <span aria-current="page">{storage.place}</span>}</li>
        {crumbsOf(path).map((crumb, index, all) => {
          const name = index === 0 && load.state === 'ready' && load.folder.source?.path === crumb.path
            ? load.folder.source.label ?? crumb.name : folderName(crumb.path, crumb.name, t);
          return (
            <li key={crumb.path}>
              {index === all.length - 1 ? <span aria-current="page">{name}</span>
                : <button type="button" className="link" onClick={() => open(crumb.path)}>{name}</button>}
            </li>
          );
        })}
      </ol>
    </nav>
  );

  const toolbar = (
    <div className="toolbar start">
      <label className="search" htmlFor={filterId}>
        <span className="sr-only">{t('storage.view.filter')}</span>
        <Icon name="search" size={16} />
        <input id={filterId} type="search" value={query} placeholder={t('storage.view.filter')} maxLength={200}
          disabled={load.state !== 'ready'} onChange={(event) => setQuery(event.target.value)} />
      </label>
      <button type="button" className="btn sm" onClick={() => fetchFolder(path)} disabled={load.state === 'loading'}>
        <Icon name="sync" size={16} /> {t('plaud.refresh')}
      </button>
      {writable && (
        <button type="button" className="btn sm primary" onClick={() => { setNotice(null); setUpload([]); }}>
          <Icon name="upload" size={16} /> {t('storage.view.upload')}
        </button>
      )}
    </div>
  );

  let body;
  if (load.state === 'loading') {
    body = (
      <div className="list" aria-busy="true">
        <p className="sr-only" role="status">{t('storage.view.loading')}</p>
        {[0, 1, 2, 3].map((row) => <div key={row} className="skel" />)}
      </div>
    );
  } else if (load.state === 'failed') {
    body = (
      <div className="alert error" role="alert">
        <Icon name="alert" size={18} /><span className="grow">{load.problem}</span>
        {!load.gone && <button type="button" className="btn sm" onClick={() => fetchFolder(path)}>{t('plaud.retry')}</button>}
        <a className="btn sm" href={settingsHref('mcps')}>{t('storage.view.openSettings')}</a>
      </div>
    );
  } else {
    const { folder } = load;
    const needle = query.trim().toLocaleLowerCase();
    const matches = (name: string) => !needle || name.toLocaleLowerCase().includes(needle);
    const folders = folder.folders.filter((entry) => matches(entry.label ?? entry.name));
    const files = folder.files.filter((entry) => matches(entry.document?.title ?? entry.name));
    const open = picked && folder.files.some((file) => file.path === picked.path) ? picked : null;
    const empty = folder.folders.length === 0 && folder.files.length === 0;
    body = (
      <div className={open ? 'storage-split open' : 'storage-split'}>
        <div
          className={`storage-list${hot ? ' hot' : ''}`}
          onDragOver={writable ? (event) => { event.preventDefault(); setHot(true); } : undefined}
          onDragLeave={writable ? () => setHot(false) : undefined}
          onDrop={writable ? (event) => {
            event.preventDefault();
            setHot(false);
            if (event.dataTransfer.files.length) { setNotice(null); setUpload(Array.from(event.dataTransfer.files)); }
          } : undefined}
        >
          {!folder.writable && <p className="note">{t('storage.view.reserved')}</p>}
          {folder.source && (
            <p className="note">{t('storage.view.sourceNote', { name: folder.source.label ?? '' })}{' '}
              {folder.source.sourceId && <a href={sourceHref(folder.source.sourceId)}>{t('storage.view.openSource')}</a>}</p>
          )}
          {empty ? (
            <div className="state"><h3>{t('storage.view.empty')}</h3>{writable && <p className="muted">{t('storage.view.emptyDrop')}</p>}</div>
          ) : folders.length + files.length === 0 ? (
            <div className="state"><h3>{t('storage.view.noMatch')}</h3>
              <button type="button" className="btn" onClick={() => setQuery('')}>{t('meetings.clearSearch')}</button>
            </div>
          ) : (
            <div className="tablewrap">
              <table className="storage-table">
                <thead><tr>
                  <th scope="col">{t('storage.view.name')}</th>
                  <th scope="col" className="hide-sm">{t('storage.view.by')}</th>
                  <th scope="col" className="num">{t('storage.view.size')}</th>
                  <th scope="col" className="hide-sm">{t('storage.view.changed')}</th>
                </tr></thead>
                <tbody>
                  {folders.map((entry) => (
                    <tr key={entry.path}>
                      <td><button type="button" className="row-link" onClick={() => setPathFrom(entry)}>
                        <Icon name="folder" size={16} /> <span>{folderLabel(entry, t)}</span></button></td>
                      <td className="hide-sm">{folderBy(entry, t)}</td>
                      <td className="num">—</td>
                      <td className="hide-sm">—</td>
                    </tr>
                  ))}
                  {files.map((file) => (
                    <tr key={file.path} aria-current={open?.path === file.path ? 'true' : undefined}>
                      <td><button type="button" className="row-link" onClick={() => setPicked(file)}>
                        <Icon name="file" size={16} /> <span>{file.document?.title ?? file.name}</span></button></td>
                      <td className="hide-sm">{file.document
                        ? <span className="pill info">{t('storage.view.conxist')}</span>
                        : <span className="pill info">{t('storage.view.bucketOnly')}</span>}</td>
                      <td className="num">{sizeOf(file.size, language)}</td>
                      <td className="hide-sm muted">{file.changedAt ? dateTime(file.changedAt, language) : '—'}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
          {folder.next && (
            <p className="more-row">
              <button type="button" className="btn" onClick={() => void more()} disabled={load.more === 'loading'}>
                {load.more === 'loading' ? t('storage.view.loadingMore') : t('storage.view.more')}
              </button>
            </p>
          )}
          {load.more !== 'idle' && load.more !== 'loading' && <p className="alert error" role="alert"><Icon name="alert" size={18} /> {load.more}</p>}
        </div>
        {open && <StorageFile key={open.path} file={open} onClose={() => setPicked(null)} />}
      </div>
    );
  }

  function setPathFrom(entry: StorageFolderEntry) {
    open(entry.path);
  }

  return (
    <aside className="explorer source-page storage-view" aria-labelledby="storage-title">
      {header}
      {crumbs}
      {toolbar}
      {notice && <p ref={noticeRef} tabIndex={-1} role="status" className="alert ok done-note"><Icon name="check" size={18} /><span>{notice}</span></p>}
      {body}
      {upload && load.state === 'ready' && (
        <StorageUploadDialog folder={load.folder} initial={upload} onClose={() => setUpload(null)}
          onDone={() => { fetchFolder(path); onChanged(); }}
          onUploaded={(count) => {
            setUpload(null);
            setNotice(t('storage.upload.success', { count, place: `${load.folder.place}${load.folder.path}` }));
          }} />
      )}
    </aside>
  );
}

function folderName(path: string, name: string, t: ReturnType<typeof useT>): string {
  return path === '.conxist/' ? t('storage.view.conxistFolder') : name;
}

function folderLabel(entry: StorageFolderEntry, t: ReturnType<typeof useT>): string {
  if (entry.kind === 'SOURCE') return entry.label ?? entry.name;
  if (entry.kind === 'CONXIST') return t('storage.view.conxistFolder');
  return entry.name;
}

function folderBy(entry: StorageFolderEntry, t: ReturnType<typeof useT>) {
  if (entry.kind === 'SOURCE') return <span className="pill info">{t('storage.view.sourceFolder')}</span>;
  if (entry.kind === 'CONXIST') return <span className="pill info">{t('storage.view.managed')}</span>;
  return <span className="muted">{t('storage.view.ownFolder')}</span>;
}

type Text = { state: 'none' } | { state: 'loading' } | { state: 'failed'; problem: string } | { state: 'ready'; text: string; cut: boolean };

/** One file: where it is, a download, and its text as plain text when ConXist has it or it is a text file. */
function StorageFile({ file, onClose }: { file: StorageFileEntry; onClose: () => void }) {
  const t = useT();
  const language = useLanguage();
  const heading = useRef<HTMLHeadingElement>(null);
  const [text, setText] = useState<Text>(() => file.document || showsText(file.name) ? { state: 'loading' } : { state: 'none' });
  const [saving, setSaving] = useState<'idle' | 'saving' | string>('idle');

  useEffect(() => { heading.current?.focus(); }, []);
  useEffect(() => {
    if (!file.document && !showsText(file.name)) return;
    let current = true;
    const read = file.document
      ? api.document(file.document.sourceId, file.document.documentId).then((view) => ({ text: view.text, cut: false }))
      : api.storageText(file.path).then((preview) => ({ text: preview.text, cut: preview.cut }));
    read.then((found) => { if (current) setText({ state: 'ready', ...found }); },
      (error: unknown) => { if (current) setText({ state: 'failed', problem: problemMessage(error, t) }); });
    return () => { current = false; };
  }, [file, t]);

  async function save() {
    setSaving('saving');
    try {
      const blob = await api.storageDownload(file.path);
      const url = URL.createObjectURL(blob);
      const link = document.createElement('a');
      link.href = url;
      link.download = file.document?.title ?? file.name;
      document.body.append(link);
      link.click();
      link.remove();
      window.setTimeout(() => URL.revokeObjectURL(url), 1000);
      setSaving('idle');
    } catch (error) {
      setSaving(problemMessage(error, t));
    }
  }

  const name = file.document?.title ?? file.name;
  return (
    <section className="storage-file" aria-labelledby="storage-file-title">
      <div className="storage-file-h">
        <h3 id="storage-file-title" ref={heading} tabIndex={-1}>{name}</h3>
        <button type="button" className="btn sm ghost" onClick={onClose} aria-label={t('storage.file.close', { name })}>
          <Icon name="close" size={16} />
        </button>
      </div>
      {file.document ? <span className="pill info">{t('storage.file.byConxist')}</span>
        : <span className="pill info">{t('storage.view.bucketOnly')}</span>}
      <dl className="summary">
        <div><dt>{t('storage.view.size')}</dt><dd>{sizeOf(file.size, language)}</dd></div>
        {file.changedAt && <div><dt>{t('storage.view.changed')}</dt><dd>{dateTime(file.changedAt, language)}</dd></div>}
        <div><dt>{t('storage.file.inConxist')}</dt><dd>{file.document
          ? <a href={sourceHref(file.document.sourceId)}>{t('storage.file.inSource', { source: file.document.sourceName, title: file.document.title })}</a>
          : t('storage.file.notInConxist')}</dd></div>
        <div><dt>{t('storage.file.inBucket')}</dt><dd><code>{file.path}</code></dd></div>
      </dl>
      <div className="row-actions">
        <button type="button" className="btn sm primary" onClick={() => void save()} disabled={saving === 'saving'}>
          <Icon name="download" size={16} /> {saving === 'saving' ? t('storage.file.downloading') : t('storage.file.download')}
        </button>
      </div>
      {saving !== 'idle' && saving !== 'saving' && <p className="alert error" role="alert"><Icon name="alert" size={18} /> {saving}</p>}
      {text.state === 'none' && <p className="note">{t('storage.file.noPreview')}</p>}
      {text.state === 'loading' && <p className="muted" role="status"><Icon name="sync" size={16} /> {t('storage.file.reading')}</p>}
      {text.state === 'failed' && <p className="alert error" role="alert"><Icon name="alert" size={18} /> {text.problem}</p>}
      {text.state === 'ready' && (
        <>
          <h4 className="storage-text-h">{file.document ? t('storage.file.readText') : t('storage.file.fileText')}</h4>
          <pre className="storage-text">{text.text}</pre>
          {text.cut && <p className="muted small">{t('storage.file.cut')}</p>}
          <p className="note">{t('storage.file.data')}</p>
        </>
      )}
    </section>
  );
}
