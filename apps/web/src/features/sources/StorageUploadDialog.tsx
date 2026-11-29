import { useId, useRef, useState } from 'react';
import { api, ApiError } from '../../api/client';
import { Dialog } from '../../components/Dialog';
import { Icon } from '../../components/Icon';
import { MAX_FILE_BYTES, problemWith } from '../../domain/files';
import { MAX_SOURCE_NAME_LENGTH, type Source } from '../../domain/model';
import { type IfExists, type StorageFolder, sizeOf } from '../../domain/storage';
import { useLanguage, useT } from '../../i18n/i18n';
import { problemMessage } from '../../i18n/problems';

/** Where one file goes: into a source (ConXist reads it), only into the bucket, or nowhere. */
type Route = 'source' | 'bucket' | 'skip';
type Status = 'waiting' | 'sending' | 'done' | 'failed' | 'exists';

interface Item {
  key: string;
  file: File;
  /** Set when ConXist can't read the file: it can still go to the bucket only. */
  unreadable: boolean;
  /** Set when the file can't go anywhere: empty or over the upload limit. */
  refused: 'empty' | 'too-large' | null;
  bucketOnly: boolean;
  status: Status;
  failure: string | null;
  ifExists: IfExists;
}

interface StorageUploadDialogProps {
  folder: StorageFolder;
  /** The workspace's upload sources a file can join. */
  sources: readonly Source[];
  initial: readonly File[];
  onClose: () => void;
  /** Called once files went up, so the folder and the Sources list read them again. */
  onDone: () => void;
}

let keys = 0;
function itemOf(file: File): Item {
  const problem = problemWith(file);
  return {
    key: `f${keys++}`, file, unreadable: problem === 'unsupported-type',
    refused: file.size === 0 ? 'empty' : file.size > MAX_FILE_BYTES ? 'too-large' : null,
    bucketOnly: true, status: 'waiting', failure: null, ifExists: 'ask',
  };
}

/**
 * Upload from the storage explorer (ADR 0036). Into a source's folder, a file ConXist can read joins that source, as
 * Add › Upload does; elsewhere the person picks a source (or a new one) or the bucket only. A file ConXist can't read
 * can still be kept in the bucket only, and a name there already asks Replace or Keep both. Nothing is sent before the
 * dialog says where each file goes.
 */
export function StorageUploadDialog({ folder, sources, initial, onClose, onDone }: StorageUploadDialogProps) {
  const t = useT();
  const language = useLanguage();
  const ids = useId();
  const input = useRef<HTMLInputElement>(null);
  const [items, setItems] = useState<Item[]>(() => initial.map(itemOf));
  const inSource = folder.source;
  const [where, setWhere] = useState<'source' | 'bucket'>(inSource || sources.length > 0 ? 'source' : 'bucket');
  const [target, setTarget] = useState<string>(sources[0]?.id ?? 'new');
  const [newName, setNewName] = useState(t('upload.name.default'));
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);
  /** Kept so sending again does not add the new source a second time. */
  const [createdId, setCreatedId] = useState<string | null>(null);

  const intoSource = inSource !== null || where === 'source';
  const routeOf = (item: Item): Route => {
    if (item.refused) return 'skip';
    if (!intoSource) return 'bucket';
    if (!item.unreadable) return 'source';
    return item.bucketOnly ? 'bucket' : 'skip';
  };
  const toSend = items.filter((item) => routeOf(item) !== 'skip' && item.status !== 'done');
  const finished = items.length > 0 && items.every((item) => routeOf(item) === 'skip' || item.status === 'done');
  const sent = items.some((item) => item.status === 'done');
  const sourceName = inSource?.label ?? (target === 'new' ? newName.trim() : sources.find((s) => s.id === target)?.name ?? '');

  const update = (key: string, change: Partial<Item>) =>
    setItems((current) => current.map((item) => item.key === key ? { ...item, ...change } : item));

  async function send() {
    if (intoSource && !inSource && target === 'new' && newName.trim() === '') {
      setProblem(t('upload.name.required'));
      return;
    }
    setBusy(true);
    setProblem(null);
    try {
      let sourceId = inSource?.sourceId ?? (target === 'new' ? createdId : target);
      if (intoSource && !sourceId) {
        sourceId = (await api.addSource({ provider: 'UPLOAD', name: newName.trim() })).id;
        setCreatedId(sourceId);
      }
      // A file ConXist can't read that joins a source waits in that source's folder, beside the source's files.
      const bucketFolder = intoSource && sourceId ? `${sourceId}/` : folder.path;
      for (const item of toSend) {
        update(item.key, { status: 'sending', failure: null });
        try {
          if (routeOf(item) === 'source' && sourceId) await api.uploadFile(sourceId, item.file);
          else await api.storageUpload(bucketFolder, item.file, item.ifExists);
          update(item.key, { status: 'done' });
        } catch (error) {
          if (error instanceof ApiError && error.code === 'storage.file-exists') {
            update(item.key, { status: 'exists', ifExists: 'keep-both' });
          } else {
            update(item.key, { status: 'failed', failure: problemMessage(error, t) });
          }
        }
      }
      onDone();
    } catch (error) {
      setProblem(problemMessage(error, t));
    } finally {
      setBusy(false);
    }
  }

  const footer = finished ? (
    <><span className="grow" /><button type="button" className="btn primary" onClick={onClose}>{t('dialog.done')}</button></>
  ) : (
    <>
      <button type="button" className="btn ghost" onClick={onClose} disabled={busy}>{sent ? t('dialog.close') : t('dialog.cancel')}</button>
      <span className="grow" />
      <button type="button" className="btn primary" onClick={() => void send()} disabled={busy || toSend.length === 0}>
        {busy ? t('storage.upload.sending') : t('storage.upload.send', { count: toSend.length })}
      </button>
    </>
  );

  const place = inSource ? t('storage.upload.toSource', { name: inSource.label ?? '' })
    : folder.path ? t('storage.upload.toFolder', { folder: folder.path }) : t('storage.upload.toTop', { place: folder.place });

  return (
    <Dialog title={place} subtitle={folder.place} icon={<Icon name="upload" />} closeLabel={t('dialog.close')}
      onClose={onClose} footer={footer} closable={!busy} step={finished ? 'done' : 'files'} wide>
      <div className="m-body storage-upload">
        {problem && <p className="alert error" role="alert"><Icon name="alert" size={18} />{problem}</p>}
        {inSource && <p className="lead">{t('storage.upload.sourceLead', { name: inSource.label ?? '', place: folder.place })}</p>}
        {!inSource && (
          <fieldset className="where" disabled={busy || sent}>
            <legend>{t('storage.upload.where')}</legend>
            <label className={`where-opt${where === 'source' ? ' on' : ''}`}>
              <input type="radio" name={`${ids}-where`} checked={where === 'source'} onChange={() => setWhere('source')} />
              <span><b>{t('storage.upload.addToSource')}</b><small>{t('storage.upload.addToSourceHelp')}</small></span>
            </label>
            {where === 'source' && (
              <div className="where-pick">
                <label htmlFor={`${ids}-source`}>{t('storage.upload.source')}</label>
                <select id={`${ids}-source`} value={target} onChange={(event) => setTarget(event.target.value)}>
                  {sources.map((source) => <option key={source.id} value={source.id}>{source.name}</option>)}
                  <option value="new">{t('storage.upload.newSource')}</option>
                </select>
                {target === 'new' && (
                  <>
                    <label htmlFor={`${ids}-name`}>{t('upload.name.label')}</label>
                    <input id={`${ids}-name`} type="text" value={newName} maxLength={MAX_SOURCE_NAME_LENGTH}
                      onChange={(event) => setNewName(event.target.value)} />
                  </>
                )}
              </div>
            )}
            <label className={`where-opt${where === 'bucket' ? ' on' : ''}`}>
              <input type="radio" name={`${ids}-where`} checked={where === 'bucket'} onChange={() => setWhere('bucket')} />
              <span><b>{t('storage.upload.bucketOnly')}</b><small>{t('storage.upload.bucketOnlyHelp', { folder: folder.path || folder.place })}</small></span>
            </label>
          </fieldset>
        )}
        <ul className="files" aria-live="polite">
          {items.map((item) => (
            <li key={item.key} className={item.status === 'failed' || item.refused ? 'bad' : undefined}>
              <Icon name={item.status === 'done' ? 'check' : item.status === 'failed' ? 'alert' : 'file'} size={16} />
              <span className="fname">{item.file.name} <span className="muted">· {sizeOf(item.file.size, language)}</span>
                <small>{itemNote(item, routeOf(item), sourceName, t)}</small>
                {item.unreadable && intoSource && item.status === 'waiting' && (
                  <span className="file-choice" role="group" aria-label={t('storage.upload.unreadableLabel', { name: item.file.name })}>
                    <label><input type="radio" name={`${ids}-${item.key}`} checked={item.bucketOnly}
                      onChange={() => update(item.key, { bucketOnly: true })} /> {t('storage.upload.keepInBucket')}</label>
                    <label><input type="radio" name={`${ids}-${item.key}`} checked={!item.bucketOnly}
                      onChange={() => update(item.key, { bucketOnly: false })} /> {t('storage.upload.leaveOut')}</label>
                  </span>
                )}
                {item.status === 'exists' && (
                  <span className="file-choice" role="group" aria-label={t('storage.upload.existsLabel', { name: item.file.name })}>
                    <label><input type="radio" name={`${ids}-${item.key}-x`} checked={item.ifExists === 'replace'}
                      onChange={() => update(item.key, { ifExists: 'replace' })} /> {t('storage.upload.replace')}</label>
                    <label><input type="radio" name={`${ids}-${item.key}-x`} checked={item.ifExists === 'keep-both'}
                      onChange={() => update(item.key, { ifExists: 'keep-both' })} /> {t('storage.upload.keepBoth')}</label>
                  </span>
                )}
              </span>
              {item.status === 'waiting' && !busy && (
                <button type="button" className="btn sm ghost" aria-label={t('upload.files.remove', { name: item.file.name })}
                  onClick={() => setItems((current) => current.filter((other) => other.key !== item.key))}>
                  <Icon name="close" size={16} />
                </button>
              )}
            </li>
          ))}
        </ul>
        {!finished && (
          <div className="drop"
            onDragOver={(event) => event.preventDefault()}
            onDrop={(event) => { event.preventDefault(); setItems((current) => [...current, ...Array.from(event.dataTransfer.files).map(itemOf)]); }}>
            {t('upload.files.drop')}{' '}
            <button type="button" className="btn sm" onClick={() => input.current?.click()} disabled={busy}>{t('upload.files.choose')}</button>
            <input ref={input} type="file" multiple hidden data-testid="storage-file-input"
              onChange={(event) => {
                const picked = event.target.files;
                if (picked) setItems((current) => [...current, ...Array.from(picked).map(itemOf)]);
                event.target.value = '';
              }} />
            <div className="limits">{t('storage.upload.limits')}</div>
          </div>
        )}
      </div>
    </Dialog>
  );
}

function itemNote(item: Item, route: Route, sourceName: string, t: ReturnType<typeof useT>): string {
  if (item.status === 'sending') return route === 'source' ? t('storage.upload.reading') : t('upload.status.sending');
  if (item.status === 'done') return route === 'source' ? t('storage.upload.inSource', { name: sourceName }) : t('storage.upload.inBucket');
  if (item.status === 'failed') return item.failure ?? t('error.generic');
  if (item.status === 'exists') return t('storage.upload.exists');
  if (item.refused) return t(item.refused === 'empty' ? 'upload.files.problem.empty' : 'upload.files.problem.too-large');
  if (route === 'source') return t('storage.upload.willJoin', { name: sourceName });
  if (item.unreadable && route === 'skip') return t('storage.upload.leftOut');
  if (item.unreadable) return t('storage.upload.unreadable');
  return t('storage.upload.willKeep');
}
