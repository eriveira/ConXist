import { useEffect, useState } from 'react';

export const PAGES = ['home', 'agents', 'skills'] as const;
export type Page = (typeof PAGES)[number];
/**
 * The pages in the address: the menu's, a kept source's page (#/sources/{id}, under Home since ADR 0031), and Settings
 * (opened from the workspace menu).
 */
export const ROUTES = [...PAGES, 'sources', 'settings'] as const;
export type RoutePage = (typeof ROUTES)[number];

/** The app opens on Agents (owner, 2026-11-27); Home holds the sources, agents and storage since ADR 0031. */
export const START_PAGE: Page = 'agents';

export function pageOf(hash: string): RoutePage {
  // #/sources/{id} is one source's page, under Sources; #/skills/{id} one skill's, under Skills.
  const name = hash.replace(/^#\/?/, '').split('/')[0];
  return ROUTES.find((page) => page === name) ?? START_PAGE;
}

export const hrefOf = (page: RoutePage) => `#/${page}`;

/** The page in the address (#/sources), so the back button and links work without a router. */
export function useRoute(): [RoutePage, (page: RoutePage) => void] {
  const [page, setPage] = useState<RoutePage>(() => pageOf(window.location.hash));

  useEffect(() => {
    const follow = () => setPage(pageOf(window.location.hash));
    window.addEventListener('hashchange', follow);
    return () => window.removeEventListener('hashchange', follow);
  }, []);

  const go = (next: RoutePage) => {
    window.location.hash = hrefOf(next);
    setPage(next);
  };
  return [page, go];
}
