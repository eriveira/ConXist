import type { ReactNode } from 'react';
import { useT } from '../../i18n/i18n';
import { AGENTS_HREF, SKILLS_HREF } from '../../navigation';

/**
 * The head of the Agents and Skills lists, the two tabs under the Agents menu item (ADR 0053): the title Agents, the
 * tabs (links, so each has its own address), then the list's lead and its buttons.
 */
export function AgentsHead({ current, titleId, lead, children }: {
  current: 'agents' | 'skills'; titleId: string; lead: string; children: ReactNode;
}) {
  const t = useT();
  return (
    <>
      <h1 id={titleId} className="page-title">{t('agents.title')}</h1>
      <nav className="tabs page-tabs" aria-label={t('agents.tabs')}>
        <a className="tab" href={AGENTS_HREF} aria-current={current === 'agents' ? 'page' : undefined}>{t('agents.title')}</a>
        <a className="tab" href={SKILLS_HREF} aria-current={current === 'skills' ? 'page' : undefined}>{t('skills.title')}</a>
      </nav>
      <div className="page-h page-h-lead">
        <p>{lead}</p>
        <div className="page-h-actions">{children}</div>
      </div>
    </>
  );
}
