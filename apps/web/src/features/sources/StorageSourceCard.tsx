import { Icon } from '../../components/Icon';
import type { StorageConnection } from '../../domain/storage';
import { useT } from '../../i18n/i18n';
import { STORAGE_HREF } from '../../navigation';

/** The workspace's storage in Sources (ADR 0036): which bucket, and the way into its view beside the lanes. */
export function StorageSourceCard({ storage, open = false }: { storage: StorageConnection; open?: boolean }) {
  const t = useT();
  return (
    <article className={`node${open ? ' on' : ''}`} aria-label={storage.name}>
      <div className="nhead">
        <span className="storage-logo" aria-hidden="true"><Icon name="storage" size={18} /></span>
        <div className="ntext">
          <div className="ncat">R2</div>
          <h3 className="ntitle">{storage.name}</h3>
          <p className="nsub">{storage.place}</p>
        </div>
      </div>
      <div className="nbody">
        <div className="nrow">
          <span>{t('sources.storage.what')}</span>
          <a className="btn sm ghost" href={STORAGE_HREF} aria-label={t('sources.storage.openLabel', { name: storage.name })}
            aria-current={open ? 'true' : undefined}>
            {t('sources.storage.open')} <Icon name="chevron" size={16} />
          </a>
        </div>
      </div>
    </article>
  );
}
