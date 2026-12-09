import { Icon } from '../../components/Icon';
import { useT } from '../../i18n/i18n';

/** What a repository's view says when a look failed, with a way to try again. */
export function RepoFailed({ problem, onRetry }: { problem: string; onRetry: () => void }) {
  const t = useT();
  return (
    <p className="alert error" role="alert">
      <Icon name="alert" size={18} /><span className="grow">{problem}</span>
      <button type="button" className="btn sm" onClick={onRetry}>{t('plaud.retry')}</button>
    </p>
  );
}
