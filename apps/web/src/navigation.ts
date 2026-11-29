import { useEffect, useState } from 'react';
import { useNotice } from './components/useNotice';

/**
 * What Home shows (ADR 0031): its lanes, one kept source's page at #/sources/{id}, or a source's view beside the lanes
 * at #/home/sources/{id}. Sources has no menu item since ADR 0031; #/sources and its old view addresses open Home.
 */
export type Route = { page: 'home' } | { page: 'source'; sourceId: string } | { page: 'explore'; serverId: string };

const SOURCE = /^#\/sources\/([0-9a-fA-F-]{36})$/;
const EXPLORE = /^#\/(?:home\/sources|sources\/mcp)\/([0-9a-fA-F-]{36})$/;

export function routeOf(hash: string): Route {
  const explore = EXPLORE.exec(hash);
  if (explore) return { page: 'explore', serverId: explore[1] };
  const source = SOURCE.exec(hash);
  return source ? { page: 'source', sourceId: source[1] } : { page: 'home' };
}

export function sourceHref(sourceId: string): string {
  return `#/sources/${sourceId}`;
}

/** A source's view, open beside Home's lanes. */
export function exploreHref(serverId: string): string {
  return `#/home/sources/${serverId}`;
}

export const HOME_HREF = '#/home';
export const AGENTS_HREF = '#/agents';

export const SKILLS_HREF = '#/skills';
/** Opens the Skills page with the New skill dialog. */
export const NEW_SKILL_HREF = '#/skills/new';

/** Where in Agents the address points: the list of agents or skills, one agent, one skill, or a new skill. */
export type AgentsRoute =
  | { view: 'agents' }
  | { view: 'agent'; id: string }
  | { view: 'skills'; creating: boolean }
  | { view: 'skill'; id: string };

const AGENT = /^#\/agents\/([0-9a-fA-F-]{36})$/;
const SKILL = /^#\/skills\/([0-9a-fA-F-]{36})$/;

export function agentsRouteOf(hash: string): AgentsRoute {
  const agent = AGENT.exec(hash);
  if (agent) return { view: 'agent', id: agent[1] };
  const skill = SKILL.exec(hash);
  if (skill) return { view: 'skill', id: skill[1] };
  if (hash === NEW_SKILL_HREF) return { view: 'skills', creating: true };
  if (hash.startsWith(SKILLS_HREF)) return { view: 'skills', creating: false };
  return { view: 'agents' };
}

export function agentHref(agentId: string): string {
  return `#/agents/${agentId}`;
}

export function skillHref(skillId: string): string {
  return `#/skills/${skillId}`;
}

/** The part of Agents in the address, following the back button and links. */
export function useAgentsRoute(): AgentsRoute {
  const [route, setRoute] = useState(() => agentsRouteOf(window.location.hash));
  useEffect(() => {
    const onChange = () => setRoute(agentsRouteOf(window.location.hash));
    window.addEventListener('hashchange', onChange);
    return () => window.removeEventListener('hashchange', onChange);
  }, []);
  return route;
}

/**
 * The parts of a workspace's Settings, each at #/settings/{section}; #/settings opens General. Connections keeps the
 * address #/settings/mcps (ADR 0031); its APIs open at #/settings/integrations/{id}, which has no menu item of its own.
 */
export const SETTINGS_SECTIONS = ['general', 'llm', 'tuga', 'mcps', 'integrations', 'variables', 'guardrails'] as const;
export type SettingsSection = (typeof SETTINGS_SECTIONS)[number];
/** The sections the Settings menu lists. */
export const SETTINGS_MENU: readonly SettingsSection[] = SETTINGS_SECTIONS.filter((section) => section !== 'integrations');

export function settingsSectionOf(hash: string): SettingsSection {
  const name = /^#\/settings\/([a-z]+)(\/[0-9a-fA-F-]{36})?$/.exec(hash)?.[1];
  return SETTINGS_SECTIONS.find((section) => section === name) ?? 'general';
}

export function settingsHref(section: SettingsSection = 'general'): string {
  return section === 'general' ? '#/settings' : `#/settings/${section}`;
}

/** One MCP server's page in Settings, at #/settings/mcps/{id}. */
export function mcpHref(serverId: string): string {
  return `#/settings/mcps/${serverId}`;
}

/** The MCP server the address shows, if any. */
export function mcpServerIdOf(hash: string): string | null {
  return /^#\/settings\/mcps\/([0-9a-fA-F-]{36})$/.exec(hash)?.[1] ?? null;
}

/** The MCP server in the address, following the back button and links. */
export function useMcpServerId(): string | null {
  const [id, setId] = useState(() => mcpServerIdOf(window.location.hash));
  useEffect(() => {
    const onChange = () => setId(mcpServerIdOf(window.location.hash));
    window.addEventListener('hashchange', onChange);
    return () => window.removeEventListener('hashchange', onChange);
  }, []);
  return id;
}

/** One integration's page in Settings, at #/settings/integrations/{id}. */
export function integrationHref(integrationId: string): string {
  return `#/settings/integrations/${integrationId}`;
}

/** The integration the address shows, if any. */
export function integrationIdOf(hash: string): string | null {
  return /^#\/settings\/integrations\/([0-9a-fA-F-]{36})$/.exec(hash)?.[1] ?? null;
}

/** The integration in the address, following the back button and links. */
export function useIntegrationId(): string | null {
  const [id, setId] = useState(() => integrationIdOf(window.location.hash));
  useEffect(() => {
    const onChange = () => setId(integrationIdOf(window.location.hash));
    window.addEventListener('hashchange', onChange);
    return () => window.removeEventListener('hashchange', onChange);
  }, []);
  return id;
}

/** The part of Settings in the address, following the back button and links. */
export function useSettingsSection(): SettingsSection {
  const [section, setSection] = useState(() => settingsSectionOf(window.location.hash));
  useEffect(() => {
    const onChange = () => setSection(settingsSectionOf(window.location.hash));
    window.addEventListener('hashchange', onChange);
    return () => window.removeEventListener('hashchange', onChange);
  }, []);
  return section;
}

/** A notice a page leaves for the next one, such as "deleted", shown there once. */
let arrivalNotice: string | null = null;

/** Opens another page and has it show `notice` once it is there. */
export function goWithNotice(href: string, notice: string): void {
  arrivalNotice = notice;
  window.location.hash = href;
}

/**
 * The notice the last page left for this one, if any, shown on this visit only. It arrives just after the page
 * mounts, so a live region already on the page announces it, and clears itself like any other notice.
 */
export function useArrivalNotice(): string | null {
  const [notice, setNotice] = useNotice();
  useEffect(() => {
    if (arrivalNotice === null) return;
    setNotice(arrivalNotice);
    arrivalNotice = null;
  }, []);
  return notice;
}

export function useRoute(): Route {
  const [route, setRoute] = useState(() => routeOf(window.location.hash));
  useEffect(() => {
    const onChange = () => setRoute(routeOf(window.location.hash));
    window.addEventListener('hashchange', onChange);
    return () => window.removeEventListener('hashchange', onChange);
  }, []);
  return route;
}
