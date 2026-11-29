import { type ReactNode, useCallback, useEffect, useId, useState } from 'react';
import { api } from '../../api/client';
import { Icon } from '../../components/Icon';
import { Pill } from '../../components/Pill';
import type { McpCatalogue, SupportedServer } from '../../domain/mcps';
import { mcpHref } from '../../navigation';
import { useT } from '../../i18n/i18n';
import { knownText } from '../../i18n/problems';
import { McpLogo } from './McpParts';

/**
 * The servers ConXist supports, by group (ADR 0030). One the workspace has is a link to it; "Your own server" shows
 * only while the API allows adding any server by its address.
 */
export function McpPickList({ alert, onPick, onOwn, onClose, onStorage }: {
  alert: ReactNode; onPick: (server: SupportedServer) => void; onOwn: () => void; onClose: () => void;
  /** Cloudflare R2, under "Keep files" (ADR 0033); left out when not given. */
  onStorage?: () => void;
}) {
  const t = useT();
  const labels = useId();
  const [catalogue, setCatalogue] = useState<McpCatalogue | 'loading' | 'error'>('loading');
  const load = useCallback(() => {
    setCatalogue('loading');
    api.supportedMcps().then(setCatalogue, () => setCatalogue('error'));
  }, []);
  useEffect(load, [load]);

  const servers = typeof catalogue === 'object' ? catalogue.servers : [];
  const groups = [...new Set(servers.map((one) => one.group))];
  const about = (one: SupportedServer) => knownText(`mcp.pick.about.${one.id}`, 'mcp.pick.aboutAny', t);
  return (
    <div className="m-body">
      <p>{t('mcp.pick.help')}</p>
      {alert}
      {catalogue === 'loading' && <p className="mcp-wait" role="status"><Icon name="sync" /> {t('mcp.pick.loading')}</p>}
      {catalogue === 'error' && (
        <p className="alert error" role="alert">
          <Icon name="alert" /> {t('error.generic')}{' '}
          <button type="button" className="link" onClick={load}>{t('settings.retry')}</button>
        </p>
      )}
      {groups.map((group) => (
        <section key={group} className="mcp-pick-group" aria-labelledby={`${labels}-${group}`}>
          <h4 id={`${labels}-${group}`} className="mcp-pick-label">{knownText(`mcp.pick.group.${group}`, 'mcp.pick.groupAny', t)}</h4>
          <ul className="mcp-pick">
            {servers.filter((one) => one.group === group).map((one) => (
              <li key={one.id}>
                {one.serverId ? (
                  <a className="mcp-pick-row" href={mcpHref(one.serverId)} onClick={onClose}
                    aria-label={t('mcp.pick.addedLabel', { name: one.name })}>
                    <McpLogo name={one.name} icon={null} />
                    <span className="grow"><span className="vendor-name">{one.name} <Pill tone="live">{t('mcp.pick.added')}</Pill></span>
                      <span className="vendor-desc">{about(one)}</span></span>
                    <Icon name="chevron" size={16} />
                  </a>
                ) : (
                  <button type="button" className="mcp-pick-row" onClick={() => onPick(one)}>
                    <McpLogo name={one.name} icon={null} />
                    <span className="grow"><span className="vendor-name">{one.name}</span>
                      <span className="vendor-desc">{about(one)}</span></span>
                    <Icon name="chevron" size={16} />
                  </button>
                )}
              </li>
            ))}
          </ul>
        </section>
      ))}
      {typeof catalogue === 'object' && onStorage && (
        <section className="mcp-pick-group" aria-labelledby={`${labels}-storage`}>
          <h4 id={`${labels}-storage`} className="mcp-pick-label">{t('storage.pick.group')}</h4>
          <ul className="mcp-pick">
            <li>
              <button type="button" className="mcp-pick-row" onClick={onStorage}>
                <McpLogo name="R2" icon={null} />
                <span className="grow"><span className="vendor-name">{t('storage.r2')}</span>
                  <span className="vendor-desc">{t('storage.r2.about')}</span></span>
                <Icon name="chevron" size={16} />
              </button>
            </li>
          </ul>
        </section>
      )}
      {typeof catalogue === 'object' && catalogue.ownServers && (
        <ul className="mcp-pick">
          <li>
            <button type="button" className="mcp-pick-row" onClick={onOwn}>
              <span className="mcp-logo md" aria-hidden="true"><Icon name="plus" size={18} /></span>
              <span className="grow"><span className="vendor-name">{t('mcp.pick.own')}</span>
                <span className="vendor-desc">{t('mcp.pick.ownAbout')}</span></span>
              <Icon name="chevron" size={16} />
            </button>
          </li>
        </ul>
      )}
    </div>
  );
}
