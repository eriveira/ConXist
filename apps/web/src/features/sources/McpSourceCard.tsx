import { CutText } from '../../components/CutText';
import { Icon } from '../../components/Icon';
import { type McpServer, serverUsers } from '../../domain/mcps';
import { useT } from '../../i18n/i18n';
import { knownText } from '../../i18n/problems';
import { exploreHref } from '../../navigation';
import { McpLogo, McpStatusPill } from '../../components/McpParts';

/**
 * A source read live through its MCP server, on Home (ADR 0030, ADR 0032): what it gives, who uses it, and the way
 * into its view, which opens beside the lanes. A line that doesn't fit opens whole on hover, focus or tap.
 */
export function McpSourceCard({ server, open = false }: { server: McpServer; open?: boolean }) {
  const t = useT();
  const users = serverUsers(server);
  return (
    <article className={`node${open ? ' on' : ''}`} aria-label={server.name}>
      <div className="nhead">
        <McpLogo name={server.name} icon={server.icon} />
        <div className="ntext">
          <div className="ncat">MCP</div>
          <h3 className="ntitle">{server.name}</h3>
          <CutText className="nsub" text={server.view ? knownText(`sources.live.what.${server.view}`, 'sources.live.noView', t) : t('sources.live.noView')} />
        </div>
      </div>
      <div className="nbody">
        <div className="nrow">
          <span>{users.length ? t('mcp.usedBy', { names: users.join(', ') }) : t('mcp.unused')}</span>
          <McpStatusPill status={server.status} />
        </div>
        {server.view && (
          <div className="nrow">
            <span />
            <a className="btn sm ghost" href={exploreHref(server.id)} aria-label={t('sources.live.openLabel', { name: server.name })}
              aria-current={open ? 'true' : undefined}>
              {t('sources.live.open')} <Icon name="chevron" size={16} />
            </a>
          </div>
        )}
      </div>
    </article>
  );
}
