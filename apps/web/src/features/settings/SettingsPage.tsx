import { useEffect, useRef, useState } from 'react';
import { api } from '../../api/client';
import type { Workspace } from '../../domain/workspaces';
import { useT } from '../../i18n/i18n';
import type { MessageKey } from '../../i18n/messages';
import { SETTINGS_SECTIONS, settingsHref, useSettingsSection } from '../../navigation';
import { GeneralSection } from './GeneralSection';
import { GuardrailsSection } from './GuardrailsSection';
import { LoadingState } from './SettingsParts';
import { LlmProvidersSection } from './LlmProvidersSection';
import { TugaSection } from './TugaSection';
import { VariablesSection } from './VariablesSection';
import { IntegrationsSection } from '../integrations/IntegrationsSection';
import { McpsSection } from '../mcps/McpsSection';

/**
 * A workspace's Settings, opened from the workspace menu: General, LLM providers, Tuga, MCPs, Integrations, Variables
 * and Guardrails. While adding an API is on hold (ADR 0030), Integrations shows only to a workspace that added one
 * before (owner, 2026-11-29; ADR 0031).
 */
export function SettingsPage({ workspace, onSaved, canDelete, onDeleted }: {
  workspace: Workspace; onSaved: (workspace: Workspace) => void;
  /** False for the only workspace, which stays. */
  canDelete: boolean;
  onDeleted: (workspace: Workspace) => void;
}) {
  const t = useT();
  const section = useSettingsSection();
  const nav = useRef<HTMLElement>(null);
  // On a phone the sections scroll sideways; the open one is brought into view so the person sees where they are.
  useEffect(() => {
    nav.current?.querySelector<HTMLElement>('[aria-current="page"]')
      ?.scrollIntoView?.({ inline: 'nearest', block: 'nearest' });
  }, [section]);
  const title = useRef<HTMLHeadingElement>(null);
  const hasIntegrations = useIntegrationsShown(workspace.id);
  const sections = SETTINGS_SECTIONS.filter((id) => id !== 'integrations' || hasIntegrations === true);

  // An address to Integrations a workspace without any can't use opens General instead.
  useEffect(() => {
    if (section === 'integrations' && hasIntegrations === false) window.location.replace(settingsHref('general'));
  }, [section, hasIntegrations]);

  // Opened from the workspace menu, whose link goes away: focus lands on the page, not the document.
  useEffect(() => { title.current?.focus(); }, []);

  return (
    <section className="page settings-page" aria-labelledby="settings-title">
      <div className="page-h">
        <h1 id="settings-title" ref={title} tabIndex={-1}>{t('settings.title')}</h1>
        <p>{t('settings.lead', { name: workspace.name })}</p>
      </div>
      <div className="settings-layout">
        <nav ref={nav} className="settings-nav" aria-label={t('settings.sections')}>
          {sections.map((id) => (
            <a key={id} href={settingsHref(id)} aria-current={id === section ? 'page' : undefined}>
              {t(`settings.${id}` as MessageKey)}
            </a>
          ))}
        </nav>
        <div className="settings-content">
          {section === 'general' && (
            <GeneralSection workspace={workspace} onSaved={onSaved} canDelete={canDelete} onDeleted={onDeleted} />
          )}
          {section === 'llm' && <LlmProvidersSection />}
          {section === 'tuga' && <TugaSection workspace={workspace} />}
          {section === 'mcps' && <McpsSection />}
          {section === 'integrations' && (hasIntegrations === null ? <LoadingState /> : hasIntegrations && <IntegrationsSection />)}
          {section === 'variables' && <VariablesSection />}
          {section === 'guardrails' && <GuardrailsSection workspaceId={workspace.id} />}
        </div>
      </div>
    </section>
  );
}

/**
 * Whether Integrations has something to show, once known (null until then): the workspace has an API, or adding one by
 * its address is allowed. Read once per workspace, so removing the last API keeps the section open with its notice;
 * it goes the next time Settings opens.
 */
function useIntegrationsShown(workspaceId: string): boolean | null {
  const [shown, setShown] = useState<boolean | null>(null);
  useEffect(() => {
    let current = true;
    setShown(null);
    // Not knowing whether adding is allowed counts as on hold, its default; the workspace's own APIs still decide.
    Promise.all([api.integrations(), api.supportedMcps().then((catalogue) => catalogue.ownServers, () => false)])
      .then(([integrations, canAdd]) => { if (current) setShown(integrations.length > 0 || canAdd); })
      // Not knowing is not "none": the section stays, and shows its own error if the list can't load.
      .catch(() => { if (current) setShown(true); });
    return () => { current = false; };
  }, [workspaceId]);
  return shown;
}
