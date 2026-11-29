import { type FormEvent, useId, useMemo, useState } from 'react';
import { api, ApiError } from '../../api/client';
import { Dialog } from '../../components/Dialog';
import { Icon } from '../../components/Icon';
import {
  endingOf, fieldOf, placeOf, R2_MAX, readPastedKey, type R2BucketChoice, type R2Form, type R2Key, type StorageConnection,
} from '../../domain/storage';
import { useT } from '../../i18n/i18n';
import type { MessageKey } from '../../i18n/messages';
import { problemMessage } from '../../i18n/problems';

/** Where Cloudflare makes R2 API tokens; the dashboard fills in the account. */
export const R2_TOKENS_ADDRESS = 'https://dash.cloudflare.com/?to=/:account/r2/api-tokens';
const KEY_FIELDS: readonly (keyof R2Key)[] = ['accountId', 'accessKeyId', 'secret'];
const DEFAULT_FOLDER = 'conxist/';

type Step = 'key' | 'bucket' | 'folder';
type Problem = { field: keyof R2Form | null; text: string } | null;

/**
 * Connects Cloudflare R2 as the workspace's storage (ADR 0033) in three steps (owner, 2026-11-29): the key, pasted as
 * Cloudflare shows it or typed; the bucket, picked from what the key can see or typed for a key made for one bucket;
 * then the folder, checked by writing, reading and removing a file before Connect. Keys show only their last 4
 * characters. With storage already connected it switches, and says earlier files stay where they are.
 */
export function R2Dialog({ current, onClose, onConnected }: {
  current: StorageConnection | null; onClose: () => void; onConnected: (storage: StorageConnection) => void;
}) {
  const t = useT();
  const id = useId();
  const [step, setStep] = useState<Step>('key');
  const [typing, setTyping] = useState(false);
  const [pasted, setPasted] = useState('');
  const [typed, setTyped] = useState<R2Key>({ accountId: current?.accountId ?? '', accessKeyId: '', secret: '' });
  const [choice, setChoice] = useState<R2BucketChoice | null>(null);
  const [bucket, setBucket] = useState(current?.bucket ?? '');
  const [folder, setFolder] = useState(current ? current.folder : DEFAULT_FOLDER);
  const [busy, setBusy] = useState<'key' | 'bucket' | 'test' | 'connect' | null>(null);
  const [problem, setProblem] = useState<Problem>(null);
  const [tested, setTested] = useState<string | null>(null);

  const found = useMemo(() => readPastedKey(pasted), [pasted]);
  const anyFound = Boolean(found.accountId || found.accessKeyId || found.secret);
  const key: R2Key = typing ? typed : { accountId: found.accountId, accessKeyId: found.accessKeyId, secret: found.secret };
  const form: R2Form = { ...key, bucket, folder };
  const place = placeOf(bucket, folder);
  const fieldId = (field: string) => `${id}-${field}`;

  function failed(error: unknown) {
    setProblem({ field: error instanceof ApiError ? fieldOf(error.code) : null, text: problemMessage(error, t) });
  }

  async function run(what: NonNullable<typeof busy>, action: () => Promise<void>) {
    setBusy(what);
    setProblem(null);
    try {
      await action();
    } catch (error) {
      failed(error);
    } finally {
      setBusy(null);
    }
  }

  function checkKey() {
    const missing = KEY_FIELDS.find((field) => !key[field].trim());
    if (missing) {
      setProblem({ field: typing ? missing : null, text: t(found.looksLikeEmail && !typing ? 'storage.key.email' : `storage.key.missing.${missing}`) });
      return;
    }
    void run('key', async () => {
      const buckets = await api.storageBuckets(key);
      setChoice(buckets);
      if (buckets.listed && !buckets.buckets.some((each) => each.name === bucket)) setBucket(buckets.buckets[0]?.name ?? '');
      setStep('bucket');
    });
  }

  function checkBucket() {
    if (!bucket.trim()) {
      setProblem({ field: 'bucket', text: t('storage.bucket.missing') });
      return;
    }
    void run('bucket', async () => {
      await api.reachStorageBucket(key, bucket.trim());
      setTested(null);
      setStep('folder');
    });
  }

  function test() {
    void run('test', async () => {
      await api.checkStorage(form);
      setTested(t('storage.tested', { place }));
    });
  }

  function connect(event: FormEvent) {
    event.preventDefault();
    if (step === 'key') return checkKey();
    if (step === 'bucket') return checkBucket();
    setBusy('connect');
    setProblem(null);
    api.connectStorage(form, current !== null).then(onConnected, (error: unknown) => {
      failed(error);
      setBusy(null);
    });
  }

  function back() {
    setProblem(null);
    setStep(step === 'folder' ? 'bucket' : 'key');
  }

  const formId = `${id}-form`;
  const steps: { id: Step; label: MessageKey }[] = [
    { id: 'key', label: 'storage.step.key' }, { id: 'bucket', label: 'storage.step.bucket' }, { id: 'folder', label: 'storage.step.folder' },
  ];
  const at = steps.findIndex((each) => each.id === step);
  const next: MessageKey = step === 'key' ? 'storage.key.check' : step === 'bucket' ? 'storage.bucket.next'
    : current ? 'storage.switch' : 'storage.connect';
  const nextBusy: MessageKey = step === 'folder' ? 'storage.connecting' : 'storage.checking';
  const generalProblem = problem && !problem.field;

  return (
    <Dialog title={t(current ? 'storage.dialog.change' : 'storage.dialog.title')} subtitle={t('storage.dialog.subtitle')}
      icon={<Icon name="storage" />} closeLabel={t('dialog.close')} onClose={onClose} step={`r2-${step}`} closable={!busy}
      focusFirst={step === 'key' ? (typing ? 'input' : 'textarea, .r2-again') : 'input'}
      footer={(
        <>
          {step !== 'key' && <button type="button" className="btn" onClick={back} disabled={!!busy}>{t('storage.back')}</button>}
          {step === 'folder' && (
            <button type="button" className="btn" onClick={test} disabled={!!busy}>
              {busy === 'test' ? t('storage.testing') : t('storage.test')}
            </button>
          )}
          <span className="grow" />
          <button type="button" className="btn" onClick={onClose} disabled={!!busy}>{t('dialog.cancel')}</button>
          <button type="submit" form={formId} className="btn primary" disabled={!!busy}>
            {busy && busy !== 'test' ? t(nextBusy) : t(next)}
          </button>
        </>
      )}>
      <form id={formId} className="m-body r2-connect" onSubmit={connect} noValidate>
        <ol className="r2-steps" aria-label={t('storage.steps')}>
          {steps.map((each, index) => (
            <li key={each.id} className={index < at ? 'done' : index === at ? 'on' : ''} aria-current={index === at ? 'step' : undefined}>
              {index < at && <Icon name="check" size={14} />}{index + 1}. {t(each.label)}
            </li>
          ))}
        </ol>
        {current && step === 'key' && (
          <p className="alert warn" role="note"><Icon name="info" size={18} />
            <span className="grow">{t('storage.switchNote', { place: current.place })}</span></p>
        )}

        {step === 'key' && (
          <>
            <p>{t('storage.key.lead')}</p>
            <ol className="r2-how">
              <li>{t('storage.key.how1')}</li>
              <li>{t('storage.key.how2')}</li>
              <li>{t('storage.key.how3')}</li>
            </ol>
            <a className="btn r2-open" href={R2_TOKENS_ADDRESS} target="_blank" rel="noopener noreferrer">
              {t('storage.key.open')} <span aria-hidden="true">↗</span>
            </a>
            {!typing ? (
              <div className="field">
                {!anyFound ? (
                  <>
                    <label htmlFor={fieldId('paste')}>{t('storage.key.paste')}</label>
                    <textarea id={fieldId('paste')} className="input r2-paste" rows={4} spellCheck={false} autoComplete="off"
                      value={pasted} maxLength={4000} aria-describedby={`${fieldId('paste')}-help`}
                      onChange={(event) => { setPasted(event.target.value); setProblem(null); }} />
                    <small id={`${fieldId('paste')}-help`} className="hint">{t('storage.key.pasteHelp')}</small>
                  </>
                ) : (
                  <>
                    {/* Once a key part is found the paste is not shown again: only the last 4 characters of each part. */}
                    <dl className="r2-found" aria-label={t('storage.key.found')}>
                      {KEY_FIELDS.map((field) => (
                        <div key={field}>
                          <dt>{t(`storage.field.${field}` as MessageKey)}</dt>
                          <dd>{key[field] ? <><code>…{endingOf(key[field])}</code> <span className="ok">{t('storage.key.foundOne')}</span></>
                            : <span className="muted">{t('storage.key.notFound')}</span>}</dd>
                        </div>
                      ))}
                    </dl>
                    <button type="button" className="link r2-again" onClick={() => { setPasted(''); setProblem(null); }}>
                      {t('storage.key.pasteAgain')}
                    </button>
                  </>
                )}
                <button type="button" className="link r2-again" onClick={() => { setTyping(true); setTyped(key); setProblem(null); }}>
                  {t('storage.key.typeInstead')}
                </button>
              </div>
            ) : (
              <>
                {KEY_FIELDS.map((field) => (
                  <KeyField key={field} id={fieldId(field)} field={field} value={typed[field]} problem={problem}
                    onChange={(value) => { setTyped((before) => ({ ...before, [field]: value })); setProblem(null); }} />
                ))}
                <button type="button" className="link" onClick={() => { setTyping(false); setProblem(null); }}>
                  {t('storage.key.pasteInstead')}
                </button>
              </>
            )}
          </>
        )}

        {step === 'bucket' && choice && (
          choice.listed && choice.buckets.length > 0 ? (
            <fieldset className="r2-buckets">
              <legend>{t('storage.bucket.pick')}</legend>
              {choice.buckets.map((each) => (
                <label key={each.name} className={`where-opt${bucket === each.name ? ' on' : ''}`}>
                  <input type="radio" name={`${id}-bucket`} checked={bucket === each.name} onChange={() => { setBucket(each.name); setProblem(null); }} />
                  <span><b>{each.name}</b></span>
                </label>
              ))}
              {problem?.field === 'bucket' && <span className="field-error" role="alert"><Icon name="alert" size={16} /> {problem.text}</span>}
              <small className="hint">{t('storage.bucket.private')}</small>
            </fieldset>
          ) : (
            <>
              <p className="alert info" role="note"><Icon name="info" size={18} />
                <span className="grow">{t(choice.listed ? 'storage.bucket.none' : 'storage.bucket.oneOnly')}</span></p>
              <TextField id={fieldId('bucket')} label={t('storage.bucket.name')} value={bucket} max={R2_MAX.bucket}
                placeholder="acme-conxist" problem={problem?.field === 'bucket' ? problem.text : null}
                onChange={(value) => { setBucket(value); setProblem(null); }} />
            </>
          )
        )}

        {step === 'folder' && (
          <>
            <TextField id={fieldId('folder')} label={t('storage.folder.label')} value={folder} max={R2_MAX.folder}
              help={t('storage.folder.help')} problem={problem?.field === 'folder' ? problem.text : null}
              onChange={(value) => { setFolder(value); setTested(null); setProblem(null); }} />
            <p className="r2-place-lead">{t('storage.folder.place')}</p>
            <p className="r2-place">{place}</p>
            <p className="hint">{t('storage.folder.checks')}</p>
            {tested && <p className="alert ok" role="status"><Icon name="check" size={18} /> {tested}</p>}
            <p className="hint">{t('storage.newOnly')}</p>
          </>
        )}

        {problem && (generalProblem || (step === 'key' && !typing) || (step === 'folder' && problem.field !== 'folder')
          || (step === 'bucket' && problem.field !== 'bucket')) && (
          <div className="alert error" role="alert"><Icon name="alert" size={18} />
            <span className="grow">{problem.text}</span>
          </div>
        )}
      </form>
    </Dialog>
  );
}

function KeyField({ id, field, value, problem, onChange }: {
  id: string; field: keyof R2Key; value: string; problem: Problem; onChange: (value: string) => void;
}) {
  const t = useT();
  const help: MessageKey = field === 'accountId' ? 'storage.field.accountId.help'
    : field === 'accessKeyId' ? 'storage.field.accessKeyId.help' : 'storage.field.secret.help';
  return (
    <TextField id={id} label={t(`storage.field.${field}` as MessageKey)} value={value} max={R2_MAX[field]} help={t(help)}
      secret={field !== 'accountId'} problem={problem?.field === field ? problem.text : null} onChange={onChange} />
  );
}

function TextField({ id, label, value, max, help, placeholder, secret = false, problem, onChange }: {
  id: string; label: string; value: string; max: number; help?: string; placeholder?: string; secret?: boolean;
  problem: string | null; onChange: (value: string) => void;
}) {
  const describedBy = [help ? `${id}-help` : '', problem ? `${id}-error` : ''].filter(Boolean).join(' ');
  return (
    <div className="field">
      <label htmlFor={id}>{label}</label>
      <input id={id} className="input" type={secret ? 'password' : 'text'} autoComplete="off" spellCheck={false}
        value={value} maxLength={max} placeholder={placeholder} aria-invalid={problem ? true : undefined}
        aria-describedby={describedBy || undefined} onChange={(event) => onChange(event.target.value)} />
      {problem && <span id={`${id}-error`} className="field-error" role="alert"><Icon name="alert" size={16} /> {problem}</span>}
      {help && <small id={`${id}-help`} className="hint">{help}</small>}
    </div>
  );
}
