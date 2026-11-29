import { Icon } from '../../components/Icon';
import { type McpServer, serverUsers } from '../../domain/mcps';
import { useT } from '../../i18n/i18n';
import { knownText } from '../../i18n/problems';
import { mcpSourceHref } from '../../navigation';
import { McpLogo, McpStatusPill } from '../mcps/McpParts';

/**
 * An MCP server on the Sources page (ADR 0029): what it gives, who uses it, and the way into its view. A server ConXist
 * has no view for only serves agents, and the card says so instead of offering a way in.
 */
export function McpSourceCard({ server }: { server: McpServer }) {
  const t = useT();
  const users = serverUsers(server);
  return (
    <article className="node" aria-label={server.name}>
      <div className="nhead">
        <McpLogo name={server.name} icon={server.icon} />
        <div className="ntext">
          <div className="ncat">MCP</div>
          <h3 className="ntitle">{server.name}</h3>
          <div className="nsub">{server.view ? knownText(`sources.live.what.${server.view}`, 'sources.live.noView', t) : t('sources.live.noView')}</div>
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
            <a className="btn sm ghost" href={mcpSourceHref(server.id)} aria-label={t('sources.live.openLabel', { name: server.name })}>
              {t('sources.live.open')} <Icon name="chevron" size={16} />
            </a>
          </div>
        )}
      </div>
    </article>
  );
}
