import { useCallback, useEffect, useState } from 'react';
import { api, ApiError } from '../../api/client';
import { Icon } from '../../components/Icon';
import type { McpServer } from '../../domain/mcps';
import { useT } from '../../i18n/i18n';
import { mcpHref, SOURCES_HREF } from '../../navigation';
import { McpLogo } from '../mcps/McpParts';
import { PlaudView } from './PlaudView';

type Load = { state: 'loading' } | { state: 'gone' } | { state: 'failed' } | { state: 'ready'; server: McpServer };

/**
 * An MCP server's view in Sources (ADR 0029), at #/sources/mcp/{id}: the view ConXist built for that server. A server
 * ConXist has no view for only serves agents, and the page says so.
 */
export function McpSourcePage({ serverId }: { serverId: string }) {
  const t = useT();
  const [load, setLoad] = useState<Load>({ state: 'loading' });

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

  if (load.state === 'loading') {
    return <div className="page-state" role="status"><Icon name="sync" /> {t('source.loading')}</div>;
  }
  if (load.state !== 'ready') {
    return (
      <div className="page-state" role="alert">
        <div className="panel">
          <h1>{load.state === 'gone' ? t('plaud.gone') : t('sources.error.title')}</h1>
          {load.state === 'failed'
            ? <button type="button" className="btn primary" onClick={fetchServer}>{t('sources.retry')}</button>
            : <a className="btn primary" href={SOURCES_HREF}>{t('plaud.back')}</a>}
        </div>
      </div>
    );
  }

  const { server } = load;
  const header = (
    <>
      <a className="back" href={SOURCES_HREF}><Icon name="back" size={16} /> {t('plaud.back')}</a>
      <header className="shead">
        <McpLogo name={server.name} icon={server.icon} size="lg" />
        <div className="sid">
          <div className="ncat">MCP</div>
          <h1>{server.name}</h1>
          <ul className="facts"><li>{server.view ? t('plaud.lead') : t('sources.live.noView')}</li></ul>
        </div>
        <div className="sactions">
          <a className="btn" href={mcpHref(server.id)}><Icon name="settings" size={16} /> {t('plaud.settings')}</a>
        </div>
      </header>
    </>
  );
  return (
    <section className="page source-page" aria-label={server.name}>
      {header}
      {server.view === 'plaud' && <PlaudView server={server} />}
    </section>
  );
}
