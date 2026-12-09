import { useT } from '../../i18n/i18n';

/** GitHub's view: without ConXist's own GitHub App it connects with a pasted token, so its token step shows these steps. */
export const GITHUB_VIEW = 'github';
/** GitHub's page for a new fine-grained token (ADR 0060): the person picks the repositories and read-only access. */
export const GITHUB_NEW_TOKEN_ADDRESS = 'https://github.com/settings/personal-access-tokens/new';

/** How to make the fine-grained, read-only token ConXist reads GitHub with, shown in the token step (ADR 0060). */
export function GitHubTokenSteps() {
  const t = useT();
  return (
    <>
      <p>{t('mcp.token.github.lead')}</p>
      <a className="btn mcp-open" href={GITHUB_NEW_TOKEN_ADDRESS} target="_blank" rel="noopener noreferrer">
        {t('mcp.token.github.open')} <span aria-hidden="true">↗</span>
        <span className="sr-only">{t('mcp.token.github.newTab')}</span>
      </a>
      <ol className="mcp-how">
        <li>{t('mcp.token.github.how1')}</li>
        <li>{t('mcp.token.github.how2')}</li>
        <li>{t('mcp.token.github.how3')}</li>
        <li>{t('mcp.token.github.how4')}</li>
      </ol>
    </>
  );
}
