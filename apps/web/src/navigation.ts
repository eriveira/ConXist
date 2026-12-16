import { useEffect, useState } from 'react';
import { useNotice } from './components/useNotice';

/**
 * What Sources shows (ADR 0035): its list, one kept source's page at #/sources/{id}, or a source's view beside the list
 * at #/sources/mcp/{id}, or the workspace's storage beside it at #/sources/storage (ADR 0036). The view's address under Home (#/home/sources/{id}, ADR 0032) still opens it.
 */
export type Route = { page: 'list' } | { page: 'source'; sourceId: string } | { page: 'explore'; serverId: string }
  | { page: 'storage' };

const SOURCE = /^#\/sources\/([0-9a-fA-F-]{36})$/;
const EXPLORE = /^#\/(?:home\/sources|sources\/mcp)\/([0-9a-fA-F-]{36})$/;

export function routeOf(hash: string): Route {
  if (hash === STORAGE_HREF) return { page: 'storage' };
  const explore = EXPLORE.exec(hash);
  if (explore) return { page: 'explore', serverId: explore[1] };
  const source = SOURCE.exec(hash);
  return source ? { page: 'source', sourceId: source[1] } : { page: 'list' };
}

export function sourceHref(sourceId: string): string {
  return `#/sources/${sourceId}`;
}

/** A source's view, open beside the Sources list. */
export function exploreHref(serverId: string): string {
  return `#/sources/mcp/${serverId}`;
}

export const SOURCES_HREF = '#/sources';
/** The workspace's storage, open beside the Sources list (ADR 0036). */
export const STORAGE_HREF = '#/sources/storage';
export const AGENTS_HREF = '#/agents';

/** Flows (ADR 0043): the list at #/flows, one flow's canvas at #/flows/{id}. */
export const FLOWS_HREF = '#/flows';
const FLOW = /^#\/flows\/([0-9a-fA-F-]{36})(?:\/runs\/([0-9a-fA-F-]{36}))?$/;

export function flowHref(flowId: string): string {
  return `#/flows/${flowId}`;
}

/** One run of a flow, open on its canvas: what Waiting for approval links to (ADR 0059). */
export function flowRunHref(flowId: string, runId: string): string {
  return `#/flows/${flowId}/runs/${runId}`;
}

/** The run the address opens on its flow's canvas, or null. */
export function runIdOf(hash: string): string | null {
  return FLOW.exec(hash)?.[2] ?? null;
}

/** The flow the address opens, or null for the list. */
export function flowIdOf(hash: string): string | null {
  return FLOW.exec(hash)?.[1] ?? null;
}

/** The flow in the address, following the back button and links. */
export function useFlowId(): string | null {
  const [id, setId] = useState(() => flowIdOf(window.location.hash));
  useEffect(() => {
    const onChange = () => setId(flowIdOf(window.location.hash));
    window.addEventListener('hashchange', onChange);
    return () => window.removeEventListener('hashchange', onChange);
  }, []);
  return id;
}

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
 * address #/settings/mcps (ADR 0032); its APIs open at #/settings/integrations/{id}, which has no menu item of its own.
 */
export const SETTINGS_SECTIONS = ['general', 'llm', 'knowledge', 'tuga', 'mcps', 'tools', 'integrations', 'variables', 'guardrails'] as const;
export type SettingsSection = (typeof SETTINGS_SECTIONS)[number];
/** The sections the Settings menu lists. */
export const SETTINGS_MENU: readonly SettingsSection[] = SETTINGS_SECTIONS.filter((section) => section !== 'integrations');

export function settingsSectionOf(hash: string): SettingsSection {
  const name = /^#\/settings\/([a-z]+)(\/[0-9a-fA-F-]{36}|\/storage)?$/.exec(hash)?.[1];
  return SETTINGS_SECTIONS.find((section) => section === name) ?? 'general';
}

export function settingsHref(section: SettingsSection = 'general'): string {
  return section === 'general' ? '#/settings' : `#/settings/${section}`;
}

/** The storage's page in Settings › Connections: what agents may do there (ADR 0037). */
export const STORAGE_SETTINGS_HREF = '#/settings/mcps/storage';

/** Whether the address shows the storage's page in Settings, following the back button and links. */
export function useStorageSettings(): boolean {
  const [open, setOpen] = useState(() => window.location.hash === STORAGE_SETTINGS_HREF);
  useEffect(() => {
    const onChange = () => setOpen(window.location.hash === STORAGE_SETTINGS_HREF);
    window.addEventListener('hashchange', onChange);
    return () => window.removeEventListener('hashchange', onChange);
  }, []);
  return open;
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
