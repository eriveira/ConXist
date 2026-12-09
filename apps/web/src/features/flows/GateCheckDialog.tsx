import { useEffect, useId, useState } from 'react';
import { api } from '../../api/client';
import { Dialog } from '../../components/Dialog';
import { Icon } from '../../components/Icon';
import { type GateView, type RunView, afterGate, hoursLeft } from '../../domain/flowRuns';
import { useLanguage, useT } from '../../i18n/i18n';
import { problemMessage } from '../../i18n/problems';
import { leftText } from './gateText';
import { names } from './runText';

/** The most characters a reason may have; the API says so too. */
const MAX_REASON = 500;
/** The most characters an edited answer may have: as much as a test run takes in. */
const MAX_ANSWER = 150_000;

interface GateCheckDialogProps {
  flowId: string;
  flowName: string;
  view: RunView;
  gateId: string;
  /** What each box is called in this run. */
  name: (boxId: string) => string;
  onClose: () => void;
  /** The answer was taken: the run goes on, or stops at the gate. */
  onAnswered: (notice: string) => void;
}

type Step = 'check' | 'edit' | 'reject';
type Loaded = { status: 'loading' } | { status: 'error' } | { status: 'ready'; gate: GateView };

/**
 * A person checks what came into a gate, on the run (ADR 0059; the flow page has no side panel): approve it, edit then
 * approve it, or reject it with a reason. What each choice does next is worked out from the drawing, with no model.
 * The text is shown as text and never run as instructions; "Look for" is never sent to a model.
 */
export function GateCheckDialog({ flowId, flowName, view, gateId, name, onClose, onAnswered }: GateCheckDialogProps) {
  const t = useT();
  const language = useLanguage();
  const [loaded, setLoaded] = useState<Loaded>({ status: 'loading' });
  const [step, setStep] = useState<Step>('check');
  const [edit, setEdit] = useState('');
  const [reason, setReason] = useState('');
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);
  const editId = useId();
  const reasonId = useId();

  useEffect(() => {
    let live = true;
    api.flowGate(flowId, view.run.id, gateId)
      .then((gate) => { if (live) { setLoaded({ status: 'ready', gate }); setEdit(gate.text ?? ''); } })
      .catch(() => { if (live) setLoaded({ status: 'error' }); });
    return () => { live = false; };
  }, [flowId, view.run.id, gateId]);

  const gate = loaded.status === 'ready' ? loaded.gate : null;
  const title = gate?.name ?? name(gateId);
  const next = afterGate(view.graph, gateId);
  const from = view.graph.lines.find((line) => line.to === gateId)?.from;
  const when = new Intl.DateTimeFormat(language, { dateStyle: 'medium', timeStyle: 'short' });
  const subtitle = [flowName, view.run.ranOn ? t('flows.gate.check.on', { title: view.run.ranOn }) : null,
    t('flows.run.title', { when: when.format(new Date(view.run.startedAt)) }),
    from ? t('flows.gate.check.from', { box: name(from) }) : null,
    gate ? leftText(hoursLeft(gate.waitsUntil, Date.now()), t) : null].filter(Boolean).join(' · ');

  async function answer(body: Parameters<typeof api.answerFlowGate>[3], notice: string) {
    setBusy(true);
    setProblem(null);
    try {
      await api.answerFlowGate(flowId, view.run.id, gateId, body);
      onAnswered(notice);
    } catch (error) {
      setProblem(problemMessage(error, t));
      setBusy(false);
    }
  }

  const approve = () => void answer({ decision: 'APPROVE' }, t('flows.gate.check.approved', { gate: title }));
  const approveEdit = () => void answer({ decision: 'APPROVE', text: edit },
    t('flows.gate.check.approvedEdited', { gate: title }));
  const reject = () => void answer({ decision: 'REJECT', reason: reason.trim() || undefined },
    t('flows.gate.check.rejected', { gate: title }));
  const spinner = <span className="spin" aria-hidden="true" />;

  const footer = step === 'check' ? (
    <>
      <button type="button" className="btn ghost" onClick={onClose} disabled={busy}>{t('flows.gate.check.close')}</button>
      <span className="grow" />
      <button type="button" className="btn danger" disabled={!gate || busy} onClick={() => setStep('reject')}>
        {t('flows.gate.check.reject')}
      </button>
      <button type="button" className="btn" disabled={!gate?.text || busy} onClick={() => setStep('edit')}>
        {t('flows.gate.check.edit')}
      </button>
      <button type="button" className="btn primary" disabled={!gate || busy} onClick={approve}>
        {busy ? spinner : <Icon name="check" size={16} />} {t('flows.gate.check.approve')}
      </button>
    </>
  ) : step === 'edit' ? (
    <>
      <button type="button" className="btn ghost" onClick={() => setStep('check')} disabled={busy}>
        {t('flows.gate.check.cancelEdit')}
      </button>
      <span className="grow" />
      <button type="button" className="btn primary" disabled={busy || edit.trim() === ''} onClick={approveEdit}>
        {busy ? spinner : <Icon name="check" size={16} />} {t('flows.gate.check.approveEdited')}
      </button>
    </>
  ) : (
    <>
      <button type="button" className="btn ghost" onClick={() => setStep('check')} disabled={busy}>
        {t('flows.gate.check.back')}
      </button>
      <span className="grow" />
      <button type="button" className="btn danger" disabled={busy} onClick={reject}>
        {busy ? spinner : <Icon name="close" size={16} />} {t('flows.gate.check.rejectNow')}
      </button>
    </>
  );

  return (
    <Dialog title={title} subtitle={subtitle} icon={<Icon name="check" />} closeLabel={t('flows.gate.check.close')}
      onClose={onClose} step={step} closable={!busy} wide footer={footer}
      focusFirst={step === 'edit' ? `#${CSS.escape(editId)}` : step === 'reject' ? `#${CSS.escape(reasonId)}` : undefined}>
      <div className="m-body gate-check">
        {problem && <p className="alert error" role="alert"><Icon name="alert" /> {problem}</p>}
        {loaded.status === 'loading' && <p role="status"><Icon name="sync" /> {t('flows.gate.check.loading')}</p>}
        {loaded.status === 'error' && <p className="alert error" role="alert"><Icon name="alert" /> {t('flows.gate.check.failed')}</p>}
        {gate && (
          <>
            <h3>{t(step === 'edit' ? 'flows.gate.check.editTitle' : step === 'reject' ? 'flows.gate.check.rejectTitle'
              : 'flows.gate.check.title')}</h3>
            {gate.lookFor && <p className="gate-look"><b>{t('flows.gate.check.lookFor')}</b> {gate.lookFor}</p>}
            {step === 'check' && (
              <>
                {gate.text === null
                  ? <p className="alert info"><Icon name="info" /> {t('flows.gate.check.noText')}</p>
                  : <pre className="gate-text" tabIndex={0} aria-label={t('flows.gate.check.textLabel')}>{gate.text}</pre>}
                <dl className="gate-next">
                  <dt>{t('flows.gate.check.ifApprove')}</dt>
                  <dd>{next.length > 0 ? t('flows.gate.check.approveNext', { boxes: names(next, name, t) })
                    : t('flows.gate.check.nothingNext')}</dd>
                  <dt>{t('flows.gate.check.ifReject')}</dt>
                  <dd>{next.length > 0 ? t('flows.gate.check.rejectNext', { boxes: names(next, name, t) })
                    : t('flows.gate.check.stopsHere')}</dd>
                </dl>
              </>
            )}
            {step === 'edit' && (
              <>
                <label htmlFor={editId}>{t('flows.gate.check.editLabel')}</label>
                <textarea id={editId} className="gate-text" value={edit} maxLength={MAX_ANSWER} rows={12}
                  onChange={(event) => setEdit(event.target.value)} />
                <p className="muted">{t('flows.gate.check.editNote')}</p>
              </>
            )}
            {step === 'reject' && (
              <>
                <label htmlFor={reasonId}>{t('flows.gate.check.reasonLabel')}</label>
                <textarea id={reasonId} value={reason} maxLength={MAX_REASON} rows={3}
                  onChange={(event) => setReason(event.target.value)} />
                <p className="muted">{next.length > 0
                  ? t('flows.gate.check.rejectNote', { boxes: names(next, name, t) }) : t('flows.gate.check.stopsHere')}</p>
              </>
            )}
          </>
        )}
      </div>
    </Dialog>
  );
}
