import { useId, useRef, useState } from 'react';
import { api, ApiError } from '../../api/client';
import { Dialog } from '../../components/Dialog';
import { Icon } from '../../components/Icon';
import { MAX_FILE_BYTES } from '../../domain/files';
import { type IfExists, type StorageFolder, sizeOf } from '../../domain/storage';
import { useLanguage, useT } from '../../i18n/i18n';
import { problemMessage } from '../../i18n/problems';

type Status = 'waiting' | 'sending' | 'done' | 'failed' | 'exists';

interface Item {
  key: string;
  file: File;
  /** Set when the file can't go up: empty or over the upload limit. */
  refused: 'empty' | 'too-large' | null;
  status: Status;
  failure: string | null;
  ifExists: IfExists;
  /** In a folder agents can read: whether ConXist read the file once it was up; null before, or elsewhere. */
  read: boolean | null;
}

interface StorageUploadDialogProps {
  folder: StorageFolder;
  initial: readonly File[];
  onClose: () => void;
  /** Called once files went up, so the folder reads them again. */
  onDone: () => void;
  /**
   * Called when every file went up: the dialog's work is done, so it closes and the page says so. {@code read} counts
   * the files ConXist read, in a folder agents can read; null elsewhere.
   */
  onUploaded: (count: number, read: number | null) => void;
}

let keys = 0;
function itemOf(file: File): Item {
  return {
    key: `f${keys++}`, file, refused: file.size === 0 ? 'empty' : file.size > MAX_FILE_BYTES ? 'too-large' : null,
    status: 'waiting', failure: null, ifExists: 'ask', read: null,
  };
}

/**
 * Upload from the storage explorer (ADR 0036): files go into the folder open in the bucket, as they are. In a folder
 * agents can read (ADR 0038), ConXist then reads each one; one it can't read stays in the bucket as it is. A name
 * there already asks Replace or Keep both.
 */
export function StorageUploadDialog({ folder, initial, onClose, onDone, onUploaded }: StorageUploadDialogProps) {
  const t = useT();
  const language = useLanguage();
  const ids = useId();
  const input = useRef<HTMLInputElement>(null);
  const [items, setItems] = useState<Item[]>(() => initial.map(itemOf));
  const [busy, setBusy] = useState(false);

  const toSend = items.filter((item) => !item.refused && item.status !== 'done');
  const finished = items.length > 0 && items.every((item) => item.refused || item.status === 'done');
  const sent = items.some((item) => item.status === 'done');

  const update = (key: string, change: Partial<Item>) =>
    setItems((current) => current.map((item) => item.key === key ? { ...item, ...change } : item));

  async function send() {
    setBusy(true);
    let failed = false;
    let readNow = 0;
    for (const item of toSend) {
      update(item.key, { status: 'sending', failure: null });
      try {
        const entry = await api.storageUpload(folder.path, item.file, item.ifExists);
        let read: boolean | null = null;
        if (folder.reading) {
          read = await api.setFileReading(entry.path, true).then(() => true, () => false);
          if (read) readNow++;
        }
        update(item.key, { status: 'done', read });
      } catch (error) {
        if (error instanceof ApiError && error.code === 'storage.file-exists') {
          failed = true;
          update(item.key, { status: 'exists', ifExists: 'keep-both' });
        } else {
          failed = true;
          update(item.key, { status: 'failed', failure: problemMessage(error, t) });
        }
      }
    }
    onDone();
    setBusy(false);
    const before = items.filter((item) => item.status === 'done');
    const uploaded = before.length + toSend.length;
    const read = folder.reading ? before.filter((item) => item.read).length + readNow : null;
    if (!failed && items.every((item) => !item.refused)) onUploaded(uploaded, read);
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

  const place = folder.path ? t('storage.upload.toFolder', { folder: folder.source?.label ?? folder.path }) : t('storage.upload.toTop', { place: folder.place });

  return (
    <Dialog title={place} subtitle={folder.place} icon={<Icon name="upload" />} closeLabel={t('dialog.close')}
      onClose={onClose} footer={footer} closable={!busy} step={finished ? 'done' : 'files'} wide>
      <div className="m-body storage-upload">
        <p className="lead">{t(folder.reading ? 'storage.upload.asIsRead' : 'storage.upload.asIs', { place: `${folder.place}${folder.path}` })}</p>
        <ul className="files" aria-live="polite">
          {items.map((item) => (
            <li key={item.key} className={item.status === 'failed' || item.refused ? 'bad' : undefined}>
              <Icon name={item.status === 'done' ? 'check' : item.status === 'failed' ? 'alert' : 'file'} size={16} />
              <span className="fname">{item.file.name} <span className="muted">· {sizeOf(item.file.size, language)}</span>
                <small>{itemNote(item, t)}</small>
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

function itemNote(item: Item, t: ReturnType<typeof useT>): string {
  if (item.status === 'sending') return t('upload.status.sending');
  if (item.status === 'done') return item.read === false ? t('storage.upload.keptOnly') : t('storage.upload.inBucket');
  if (item.status === 'failed') return item.failure ?? t('error.generic');
  if (item.status === 'exists') return t('storage.upload.exists');
  if (item.refused) return t(item.refused === 'empty' ? 'upload.files.problem.empty' : 'upload.files.problem.too-large');
  return t('storage.upload.willKeep');
}
