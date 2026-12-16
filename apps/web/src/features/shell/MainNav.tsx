import { useEffect, useRef } from 'react';
import { Icon, type IconName } from '../../components/Icon';
import { useT } from '../../i18n/i18n';
import type { MessageKey } from '../../i18n/messages';
import { useWaiting } from '../flows/useWaiting';
import { hrefOf, menuItemOf, PAGES, type Page, type RoutePage } from './useRoute';

const ICONS: Record<Page, IconName> = {
  home: 'home', flows: 'flow', sources: 'sources', agents: 'agents', knowledge: 'knowledge',
};

/**
 * Home, Flows, Sources, Agents, Knowledge (ADR 0070). The current page is underlined; a source's page and view are under Sources, skills under
 * Agents. Flows counts what waits for approval (ADR 0059).
 */
export function MainNav({ page }: { page: RoutePage }) {
  const t = useT();
  const navRef = useRef<HTMLElement>(null);
  const waiting = useWaiting()?.length ?? 0;
  // On a phone the menu scrolls sideways; keep the current page in view so the person sees where they are.
  useEffect(() => {
    navRef.current?.querySelector('[aria-current="page"]')?.scrollIntoView?.({ block: 'nearest', inline: 'nearest' });
  }, [page]);
  return (
    <nav ref={navRef} className="main-nav" aria-label={t('nav.label')}>
      {PAGES.map((id) => (
        <a key={id} href={hrefOf(id)} aria-current={id === menuItemOf(page) ? 'page' : undefined}>
          <Icon name={ICONS[id]} size={18} />
          <span>{t(`nav.${id}` as MessageKey)}</span>
          {id === 'flows' && waiting > 0 && (
            <>
              <span className="nav-badge" aria-hidden="true">{waiting}</span>
              <span className="sr-only">{t('flows.waiting.count', { count: waiting })}</span>
            </>
          )}
        </a>
      ))}
    </nav>
  );
}
