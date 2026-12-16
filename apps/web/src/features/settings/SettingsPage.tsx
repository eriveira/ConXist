import { useEffect, useRef } from 'react';
import type { Workspace } from '../../domain/workspaces';
import { useT } from '../../i18n/i18n';
import type { MessageKey } from '../../i18n/messages';
import { SETTINGS_MENU, settingsHref, useSettingsSection } from '../../navigation';
import { ConxistToolsSection } from './ConxistToolsSection';
import { GeneralSection } from './GeneralSection';
import { GuardrailsSection } from './GuardrailsSection';
import { KnowledgeSection } from './KnowledgeSection';
import { LlmProvidersSection } from './LlmProvidersSection';
import { TugaSection } from './TugaSection';
import { VariablesSection } from './VariablesSection';
import { IntegrationsSection } from '../integrations/IntegrationsSection';
import { McpsSection } from '../mcps/McpsSection';

/**
 * A workspace's Settings, opened from the workspace menu: General, LLM providers, Knowledge (ADR 0070), Tuga, Connections, ConXist tools,
 * Variables and Guardrails. An API's page opens under Connections, where its card is (ADR 0032).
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

  // Opened from the workspace menu, whose link goes away: focus lands on the page, not the document.
  useEffect(() => { title.current?.focus(); }, []);

  return (
    <section className="page settings-page" aria-labelledby="settings-title">
      <div className="page-h">
        <h1 id="settings-title" ref={title} tabIndex={-1}>{t('settings.title')}</h1>
      </div>
      <div className="settings-layout">
        <nav ref={nav} className="settings-nav" aria-label={t('settings.sections')}>
          {SETTINGS_MENU.map((id) => (
            <a key={id} href={settingsHref(id)}
              aria-current={id === section || (id === 'mcps' && section === 'integrations') ? 'page' : undefined}>
              {t(`settings.${id}` as MessageKey)}
            </a>
          ))}
        </nav>
        <div className="settings-content">
          {section === 'general' && (
            <GeneralSection workspace={workspace} onSaved={onSaved} canDelete={canDelete} onDeleted={onDeleted} />
          )}
          {section === 'llm' && <LlmProvidersSection />}
          {section === 'knowledge' && <KnowledgeSection />}
          {section === 'tuga' && <TugaSection workspace={workspace} />}
          {section === 'mcps' && <McpsSection />}
          {section === 'tools' && <ConxistToolsSection />}
          {section === 'integrations' && <IntegrationsSection />}
          {section === 'variables' && <VariablesSection />}
          {section === 'guardrails' && <GuardrailsSection workspaceId={workspace.id} />}
        </div>
      </div>
    </section>
  );
}
