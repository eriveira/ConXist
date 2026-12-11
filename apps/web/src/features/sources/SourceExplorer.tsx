import { useCallback, useEffect, useRef, useState } from 'react';
import { api, ApiError } from '../../api/client';
import { Icon } from '../../components/Icon';
import type { McpServer } from '../../domain/mcps';
import { repositoryHost } from '../../domain/repositories';
import { useT } from '../../i18n/i18n';
import { SOURCES_HREF, mcpHref } from '../../navigation';
import { McpLogo } from '../../components/McpParts';
import { PlaudView } from './PlaudView';
import { RepositoryView } from './RepositoryView';

type Load = { state: 'loading' } | { state: 'gone' } | { state: 'failed' } | { state: 'ready'; server: McpServer };

/**
 * A source's view, beside the Sources list (ADR 0030, ADR 0035), at #/sources/mcp/{id}: the view ConXist built for
 * that server, read live. Close goes back to the list alone. A server that isn't a source, or has no view, says so.
 */
export function SourceExplorer({ serverId }: { serverId: string }) {
  const t = useT();
  const [load, setLoad] = useState<Load>({ state: 'loading' });
  const title = useRef<HTMLHeadingElement>(null);

  const fetchServer = useCallback(() => {
    let current = true;
    setLoad({ state: 'loading' });
    api.mcp(serverId)
      .then((server) => { if (current) setLoad({ state: 'ready', server }); })
      .catch((error: unknown) => {
        if (current) setLoad(error instanceof ApiError && error.status === 404 ? { state: 'gone' } : { state: 'failed' });
      });
    return () => { current = false; };
  }, [serverId]);

  useEffect(() => fetchServer(), [fetchServer]);
  // Opened from a card on the lanes: focus moves to the view, so a keyboard or screen reader follows it.
  useEffect(() => { if (load.state === 'ready') title.current?.focus(); }, [load.state]);

  const close = <a className="btn sm" href={SOURCES_HREF}><Icon name="close" size={16} /> {t('explore.close')}</a>;

  if (load.state === 'loading') {
    return <aside className="explorer source-page" aria-label={t('explore.label')}><p className="muted" role="status"><Icon name="sync" size={16} /> {t('source.loading')}</p></aside>;
  }
  if (load.state !== 'ready') {
    return (
      <aside className="explorer source-page" aria-label={t('explore.label')}>
        <div className="explorer-h" role="alert">
          <h2 className="grow">{load.state === 'gone' ? t('plaud.gone') : t('sources.error.title')}</h2>
          {close}
        </div>
        {load.state === 'failed' && (
          <button type="button" className="btn primary" onClick={fetchServer}>{t('sources.retry')}</button>
        )}
      </aside>
    );
  }

  const { server } = load;
  const host = repositoryHost(server.view);
  // A code host's view opens while it plays Repository; any other view, while it plays Source (ADR 0065).
  const isSource = server.roles.includes(host ? 'REPOSITORY' : 'SOURCE');
  return (
    <aside className="explorer source-page" aria-labelledby="explorer-title">
      <div className="explorer-h">
        <McpLogo name={server.name} icon={server.icon} />
        <div className="grow">
          <h2 id="explorer-title" ref={title} tabIndex={-1}>{server.name}</h2>
          <p className="muted small">{!isSource || !server.view ? t(host ? 'explore.notRepository' : 'explore.notSource') : host ? t('repo.lead', { host }) : t('plaud.lead')}</p>
        </div>
        <a className="btn sm ghost" href={mcpHref(server.id)} aria-label={t('explore.settingsLabel', { name: server.name })}>
          <Icon name="settings" size={16} /> {t('plaud.settings')}
        </a>
        {close}
      </div>
      {isSource && server.view === 'plaud' && <PlaudView server={server} />}
      {isSource && host && <RepositoryView server={server} host={host} />}
    </aside>
  );
}
