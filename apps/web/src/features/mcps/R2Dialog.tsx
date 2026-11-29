import { type FormEvent, useId, useState } from 'react';
import { api, ApiError } from '../../api/client';
import { Dialog } from '../../components/Dialog';
import { Icon } from '../../components/Icon';
import { fieldOf, placeOf, R2_MAX, type R2Form, type StorageConnection } from '../../domain/storage';
import { useT } from '../../i18n/i18n';
import type { MessageKey } from '../../i18n/messages';
import { problemMessage } from '../../i18n/problems';

const FIELDS: readonly (keyof R2Form)[] = ['accountId', 'bucket', 'folder', 'accessKeyId', 'secret'];

/**
 * Connects Cloudflare R2 as the workspace's storage (ADR 0033): its account, bucket, folder and an API token for that
 * bucket. Test connection writes, reads and removes a file there, and Connect does the same before saving. With
 * storage already connected it switches, and says earlier files stay where they are.
 */
export function R2Dialog({ current, onClose, onConnected }: {
  current: StorageConnection | null; onClose: () => void; onConnected: (storage: StorageConnection) => void;
}) {
  const t = useT();
  const id = useId();
  const [form, setForm] = useState<R2Form>({
    accountId: current?.accountId ?? '', bucket: current?.bucket ?? '', folder: current?.folder ?? '',
    accessKeyId: '', secret: '',
  });
  const [busy, setBusy] = useState<'test' | 'connect' | null>(null);
  const [problem, setProblem] = useState<{ field: keyof R2Form | null; text: string } | null>(null);
  const [tested, setTested] = useState<string | null>(null);

  const place = placeOf(form.bucket, form.folder);

  function change(field: keyof R2Form, value: string) {
    setForm((before) => ({ ...before, [field]: value }));
    setTested(null);
    if (problem) setProblem(null);
  }

  function failed(error: unknown) {
    setProblem({ field: error instanceof ApiError ? fieldOf(error.code) : null, text: problemMessage(error, t) });
  }

  async function test() {
    setBusy('test');
    setProblem(null);
    try {
      await api.checkStorage(form);
      setTested(t('storage.tested', { place }));
    } catch (error) {
      failed(error);
    } finally {
      setBusy(null);
    }
  }

  async function connect(event: FormEvent) {
    event.preventDefault();
    setBusy('connect');
    setProblem(null);
    try {
      onConnected(await api.connectStorage(form, current !== null));
    } catch (error) {
      failed(error);
      setBusy(null);
    }
  }

  const formId = `${id}-form`;
  const fieldId = (field: keyof R2Form) => `${id}-${field}`;
  const helpOf = (field: keyof R2Form): MessageKey | null =>
    field === 'accountId' ? 'storage.field.accountId.help' : field === 'folder' ? 'storage.field.folder.help'
      : field === 'accessKeyId' ? 'storage.field.accessKeyId.help' : field === 'secret' ? 'storage.field.secret.help' : null;

  return (
    <Dialog title={t(current ? 'storage.dialog.change' : 'storage.dialog.title')} subtitle={t('storage.dialog.subtitle')}
      icon={<Icon name="storage" />} closeLabel={t('dialog.close')} onClose={onClose} step="r2" closable={!busy}
      focusFirst="input"
      footer={(
        <>
          <button type="button" className="btn" onClick={() => void test()} disabled={!!busy}>
            {busy === 'test' ? t('storage.testing') : t('storage.test')}
          </button>
          <span className="grow" />
          <button type="button" className="btn" onClick={onClose} disabled={!!busy}>{t('dialog.cancel')}</button>
          <button type="submit" form={formId} className="btn primary" disabled={!!busy}>
            {busy === 'connect' ? t('storage.connecting') : t(current ? 'storage.switch' : 'storage.connect')}
          </button>
        </>
      )}>
      <form id={formId} className="m-body" onSubmit={(event) => void connect(event)} noValidate>
        <p>{t('storage.dialog.lead')}</p>
        {current && (
          <p className="alert warn" role="note"><Icon name="info" size={18} />
            <span className="grow">{t('storage.switchNote', { place: current.place })}</span></p>
        )}
        {FIELDS.map((field) => {
          const help = helpOf(field);
          const wrong = problem?.field === field;
          const describedBy = [help ? `${fieldId(field)}-help` : '', wrong ? `${fieldId(field)}-error` : ''].filter(Boolean).join(' ');
          return (
            <div key={field} className="field">
              <label htmlFor={fieldId(field)}>{t(`storage.field.${field}` as MessageKey)}</label>
              <input id={fieldId(field)} className="input" type={field === 'secret' || field === 'accessKeyId' ? 'password' : 'text'}
                autoComplete="off" spellCheck={false} value={form[field]}
                maxLength={R2_MAX[field]}
                placeholder={field === 'bucket' ? 'acme-conxist' : field === 'folder' ? 'uploads/' : undefined}
                aria-invalid={wrong ? true : undefined} aria-describedby={describedBy || undefined}
                onChange={(event) => change(field, event.target.value)} />
              {wrong && <span id={`${fieldId(field)}-error`} className="field-error" role="alert"><Icon name="alert" size={16} /> {problem.text}</span>}
              {help && <small id={`${fieldId(field)}-help`} className="hint">{t(help)}</small>}
            </div>
          );
        })}
        {problem && !problem.field && (
          <p className="alert error" role="alert"><Icon name="alert" size={18} /><span className="grow">{problem.text}</span></p>
        )}
        {tested && <p className="alert ok" role="status"><Icon name="check" size={18} /> {tested}</p>}
        <p className="hint">{t('storage.newOnly')}</p>
      </form>
    </Dialog>
  );
}
