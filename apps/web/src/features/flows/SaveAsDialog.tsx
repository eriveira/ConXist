import { useCallback, useEffect, useId, useState } from 'react';
import { createPortal } from 'react-dom';
import { api } from '../../api/client';
import { Dialog } from '../../components/Dialog';
import { FieldError } from '../../components/FormParts';
import { Icon } from '../../components/Icon';
import { type ComputerFolder, type ComputerHome, newFolderProblem, shownPath } from '../../domain/computer';
import type { SavePlace } from '../../domain/flows';
import type { StorageFolder } from '../../domain/storage';
import { useT } from '../../i18n/i18n';
import type { SaveStorage } from './BoxCard';

interface SaveAsDialogProps {
  storage: SaveStorage;
  /** The computer ConXist runs on, or null when it offers no folder. */
  computer: ComputerHome | null;
  /** Where the box saves now, to open there; null opens the workspace's storage. */
  current: { place: SavePlace; folder: string } | null;
  fileName: string;
  onPick: (place: SavePlace, folder: string) => void;
  onClose: () => void;
}

/** One row of the list: a folder to open, or a file or a folder shown but not picked. */
interface Row {
  name: string;
  path: string | null;
  /** Why a folder can't be picked, such as a source's. */
  closedBy?: string;
}

interface Shown {
  place: SavePlace;
  /** The folder open: relative in storage ("" is the top), absolute on the computer. */
  path: string;
  crumbs: string[];
  parent: string | null;
  folders: Row[];
  files: string[];
  /** Why Save here is refused in this folder, or null. */
  closed: string | null;
  cut: boolean;
}

type Load = { status: 'loading' } | { status: 'failed'; message: string } | { status: 'ready'; shown: Shown };

/**
 * "Choose where to save" (owner, 2026-12-11; ADR 0067): a Save-as window, as when a browser asks where a download
 * goes. Its side list has the workspace's storage (its R2 bucket, else ConXist's) and the folders of the computer
 * ConXist runs on; a person opens folders, makes a new one, and presses Save here. A source's folder, a folder agents
 * read, and ConXist's own show but can't be picked, as the API refuses them.
 */
export function SaveAsDialog({ storage, computer, current, fileName, onPick, onClose }: SaveAsDialogProps) {
  const t = useT();
  const ids = { name: useId(), error: useId(), list: useId() };
  const [at, setAt] = useState<{ place: SavePlace; path: string | null }>(() => current
    ? { place: current.place, path: current.folder }
    : { place: 'STORAGE', path: '' });
  const [load, setLoad] = useState<Load>({ status: 'loading' });
  /** Folders made in storage that hold no file yet: a bucket has no empty folders. */
  const [made, setMade] = useState<string[]>([]);
  const [naming, setNaming] = useState<string | null>(null);
  const [creating, setCreating] = useState(false);
  const [createError, setCreateError] = useState<string | null>(null);
  const storageLabel = storage.place ? t('flows.saveAs.r2', { place: storage.place }) : t('storage.conxist.name');

  const fromStorage = useCallback((folder: StorageFolder | null, path: string): Shown => {
    const own = (folder?.folders ?? []).map((entry): Row => ({
      name: entry.name, path: entry.path,
      closedBy: entry.kind === 'SOURCE' ? t('flows.saveAs.sourceFolder', { name: entry.label ?? entry.name })
        : entry.kind === 'CONXIST' ? t('flows.saveAs.conxistFolder')
          : entry.reading ? t('flows.saveAs.readingFolder') : undefined,
    }));
    const extra = made.filter((each) => each.startsWith(path) && each !== path && !each.slice(path.length, -1).includes('/')
      && !own.some((row) => row.path === each)).map((each): Row => ({ name: each.slice(path.length, -1), path: each }));
    const parts = path.split('/').filter(Boolean);
    return {
      place: 'STORAGE', path, crumbs: [storageLabel, ...parts],
      parent: path ? parts.slice(0, -1).map((part) => `${part}/`).join('') : null,
      folders: [...own, ...extra].sort((a, b) => a.name.localeCompare(b.name)),
      files: (folder?.files ?? []).map((file) => file.name),
      closed: !path ? t('flows.saveAs.pickInside')
        : folder?.source ? t('flows.saveAs.sourceFolder', { name: folder.source.label ?? folder.source.name })
          : folder && !folder.writable ? t('flows.saveAs.conxistFolder')
            : folder?.reading ? t('flows.saveAs.readingFolder') : null,
      cut: folder?.next != null,
    };
  }, [made, storageLabel, t]);

  const fromComputer = useCallback((folder: ComputerFolder): Shown => ({
    place: 'COMPUTER', path: folder.path, crumbs: [t('flows.saveAs.computer'), ...folder.shown.split('/').filter(Boolean)
      .map((part, index) => (index === 0 && part === '~' ? (computer?.places[0]?.label ?? part) : part))],
    parent: folder.parent, folders: folder.folders.map((entry) => ({ name: entry.name, path: entry.path })),
    files: folder.files, closed: null, cut: folder.cut,
  }), [computer, t]);

  useEffect(() => {
    let live = true;
    setLoad({ status: 'loading' });
    const asked = at.place === 'COMPUTER'
      ? api.computerFolder(at.path).then(fromComputer)
      : api.storageFolder(at.path ?? '', null).then((folder) => fromStorage(folder, at.path ?? ''))
        // A folder made here holds nothing yet, so storage has nothing to list.
        .catch((error: unknown) => { if (made.includes(at.path ?? '')) return fromStorage(null, at.path ?? ''); throw error; });
    asked.then((shown) => { if (live) setLoad({ status: 'ready', shown }); })
      .catch(() => { if (live) setLoad({ status: 'failed', message: t(at.place === 'COMPUTER' ? 'flows.saveAs.computerFailed' : 'flows.saveAs.storageFailed') }); });
    return () => { live = false; };
  }, [at, fromComputer, fromStorage, made, t]);

  const open = (place: SavePlace, path: string | null) => { setNaming(null); setCreateError(null); setAt({ place, path }); };
  const shown = load.status === 'ready' ? load.shown : null;
  const problem = naming !== null ? newFolderProblem(naming) : null;

  const create = () => {
    if (!shown || naming === null || problem || !naming.trim()) return;
    const name = naming.trim();
    if (shown.folders.some((row) => row.name.toLowerCase() === name.toLowerCase())) {
      setCreateError(t('flows.saveAs.nameTaken'));
      return;
    }
    if (shown.place === 'STORAGE') {
      const path = `${shown.path}${name}/`;
      setMade((before) => [...before, path]);
      open('STORAGE', path);
      return;
    }
    setCreating(true);
    api.createComputerFolder(shown.path, name)
      .then((folder) => { setNaming(null); setCreateError(null); setLoad({ status: 'ready', shown: fromComputer(folder) }); setAt({ place: 'COMPUTER', path: folder.path }); })
      .catch(() => setCreateError(t('flows.saveAs.createFailed')))
      .finally(() => setCreating(false));
  };

  const where = shown ? (shown.place === 'COMPUTER' ? shownPath(shown.path, computer) : shown.path) : '';
  const footer = (
    <>
      <p className="grow save-as-what">
        {shown && !shown.closed
          ? t('flows.saveAs.savesAs', { name: fileName, where })
          : shown?.closed ?? ''}
      </p>
      <button type="button" className="btn" onClick={onClose}>{t('flows.saveAs.cancel')}</button>
      <button type="button" className="btn primary" disabled={!shown || shown.closed !== null || naming !== null}
        onClick={() => shown && onPick(shown.place, shown.path)}>{t('flows.saveAs.saveHere')}</button>
    </>
  );

  // Over the whole page: the box it opens from moves and grows, and would hold it inside.
  return createPortal(
    <Dialog title={t('flows.saveAs.title')} icon={<Icon name="folder" />} closeLabel={t('flows.saveAs.close')} onClose={onClose}
      step="save-as" wide footer={footer}>
      <div className="save-as">
        <nav className="save-as-places" aria-label={t('flows.saveAs.places')}>
          <p className="save-as-group">{storage.place ? t('flows.saveAs.r2Group') : t('storage.conxist.name')}</p>
          <button type="button" className={at.place === 'STORAGE' && !at.path ? 'on' : ''} aria-current={at.place === 'STORAGE' && !at.path ? 'true' : undefined}
            onClick={() => open('STORAGE', '')}><Icon name="storage" size={16} /> {storage.place ?? t('storage.conxist.name')}</button>
          {computer && (
            <>
              <p className="save-as-group">{t('flows.saveAs.computer')}</p>
              {computer.places.map((place) => (
                <button key={place.path} type="button" className={at.place === 'COMPUTER' && at.path === place.path ? 'on' : ''}
                  aria-current={at.place === 'COMPUTER' && at.path === place.path ? 'true' : undefined}
                  onClick={() => open('COMPUTER', place.path)}><Icon name={place.path === computer.top ? 'home' : 'folder'} size={16} /> {place.label}</button>
              ))}
            </>
          )}
        </nav>
        <div className="save-as-main">
          <div className="save-as-bar">
            <button type="button" className="btn icon" aria-label={t('flows.saveAs.up')} disabled={!shown || shown.parent === null}
              onClick={() => shown && shown.parent !== null && open(shown.place, shown.parent)}><Icon name="back" /></button>
            <p className="save-as-crumbs" aria-live="polite">
              {shown?.crumbs.map((crumb, index) => (
                <span key={`${index}-${crumb}`} className={index === shown.crumbs.length - 1 ? 'here' : undefined}>
                  {index > 0 && <Icon name="chevron" size={14} />}{crumb}
                </span>
              ))}
            </p>
            <button type="button" className="btn" disabled={!shown || naming !== null || (shown.place === 'STORAGE' && shown.closed !== null && shown.path !== '')}
              onClick={() => { setNaming(''); setCreateError(null); }}><Icon name="plus" /> {t('flows.saveAs.newFolder')}</button>
          </div>
          {load.status === 'loading' && <p className="save-as-empty" role="status">{t('flows.saveAs.loading')}</p>}
          {load.status === 'failed' && <p className="alert error" role="alert"><Icon name="alert" /> {load.message}</p>}
          {shown && (
            <ul className="save-as-list" id={ids.list} aria-label={t('flows.saveAs.inFolder', { folder: shown.crumbs.at(-1) ?? '' })}>
              {naming !== null && (
                <li className="save-as-new" data-own-escape>
                  <Icon name="folder" />
                  <input id={ids.name} type="text" value={naming} aria-label={t('flows.saveAs.newFolderName')} maxLength={255}
                    autoFocus spellCheck={false} autoComplete="off" aria-invalid={problem !== null || createError !== null}
                    aria-describedby={problem || createError ? ids.error : undefined}
                    onChange={(event) => { setNaming(event.target.value); setCreateError(null); }}
                    onKeyDown={(event) => {
                      if (event.key === 'Enter') { event.preventDefault(); create(); }
                      if (event.key === 'Escape') { event.preventDefault(); event.stopPropagation(); setNaming(null); }
                    }} />
                  <button type="button" className="btn primary" disabled={!naming.trim() || problem !== null || creating} onClick={create}>
                    {t('flows.saveAs.create')}</button>
                  <button type="button" className="btn" onClick={() => setNaming(null)}>{t('flows.saveAs.cancel')}</button>
                  {(problem || createError) && <FieldError id={ids.error}>{createError ?? t('flows.saveAs.nameInvalid')}</FieldError>}
                </li>
              )}
              {shown.folders.map((row) => (
                <li key={row.path ?? row.name}>
                  {row.closedBy
                    ? <span className="save-as-row off"><Icon name="folder" /> {row.name} <small>{row.closedBy}</small></span>
                    : <button type="button" className="save-as-row" onClick={() => row.path && open(shown.place, row.path)}>
                        <Icon name="folder" /> {row.name}</button>}
                </li>
              ))}
              {shown.files.map((name) => (
                <li key={`file-${name}`}><span className="save-as-row file"><Icon name="file" /> {name}</span></li>
              ))}
              {shown.folders.length === 0 && shown.files.length === 0 && naming === null
                && <li><span className="save-as-row file">{t('flows.saveAs.emptyFolder')}</span></li>}
            </ul>
          )}
          {shown?.cut && <p className="save-as-empty">{t('flows.saveAs.cut')}</p>}
        </div>
      </div>
    </Dialog>,
    document.body,
  );
}
