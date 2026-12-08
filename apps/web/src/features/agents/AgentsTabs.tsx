import { useT } from '../../i18n/i18n';
import { AGENTS_HREF, SKILLS_HREF } from '../../navigation';

/** Agents and Skills, the two lists under the Agents menu item (ADR 0051). Links, so each has its own address. */
export function AgentsTabs({ current }: { current: 'agents' | 'skills' }) {
  const t = useT();
  return (
    <nav className="tabs page-tabs" aria-label={t('agents.tabs')}>
      <a className="tab" href={AGENTS_HREF} aria-current={current === 'agents' ? 'page' : undefined}>{t('agents.title')}</a>
      <a className="tab" href={SKILLS_HREF} aria-current={current === 'skills' ? 'page' : undefined}>{t('skills.title')}</a>
    </nav>
  );
}
