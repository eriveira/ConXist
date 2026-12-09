import { useEffect, useState } from 'react';
import { Icon } from './components/Icon';
import { useNotice } from './components/useNotice';
import { AgentPage } from './features/agents/AgentPage';
import { AgentsPage } from './features/agents/AgentsPage';
import { SkillPage } from './features/skills/SkillPage';
import { SkillsPage } from './features/skills/SkillsPage';
import type { Workspace } from './domain/workspaces';
import { AppHeader } from './features/shell/AppHeader';
import { THEMES, type Theme } from './features/shell/AccountMenu';
import { FlowPage } from './features/flows/FlowPage';
import { waitingChanged } from './features/flows/useWaiting';
import { FlowsPage } from './features/flows/FlowsPage';
import { HomePage } from './features/home/HomePage';
import { SourcesPage } from './features/sources/SourcesPage';
import { useRoute } from './features/shell/useRoute';
import { SourcePage } from './features/source/SourcePage';
import { SettingsPage } from './features/settings/SettingsPage';
import { TugaChat } from './features/tuga/TugaChat';
import { CreateWorkspacePage } from './features/workspaces/CreateWorkspacePage';
import { NewWorkspaceDialog } from './features/workspaces/NewWorkspaceDialog';
import { useWorkspaces } from './features/workspaces/useWorkspaces';
import { I18nProvider, translator } from './i18n/i18n';
import { LANGUAGES, type Language } from './i18n/messages';
import { type AgentsRoute, exploreHref, useAgentsRoute, useFlowId, useRoute as useSourceRoute } from './navigation';
import { readPreference, savePreference } from './preferences';

export function App() {
  const [language, setLanguage] = useState<Language>(() => readPreference('language', LANGUAGES, 'en'));
  const [theme, setTheme] = useState<Theme>(() => readPreference('theme', THEMES, 'system'));
  useEffect(() => {
    document.documentElement.lang = language;
    savePreference('language', language);
  }, [language]);

  useEffect(() => {
    if (theme === 'system') delete document.documentElement.dataset.theme;
    else document.documentElement.dataset.theme = theme;
    savePreference('theme', theme);
  }, [theme]);

  return (
    <I18nProvider language={language}>
      <Workspaces theme={theme} onTheme={setTheme} language={language} onLanguage={setLanguage} />
    </I18nProvider>
  );
}

interface SettingsProps {
  theme: Theme;
  onTheme: (theme: Theme) => void;
  language: Language;
  onLanguage: (language: Language) => void;
}

/** First run asks for a workspace; after that, the header and the current page. */
function Workspaces(settings: SettingsProps) {
  const t = translator(settings.language);
  const { state, retry, switchTo, created, updated, deleted, refresh } = useWorkspaces();
  const [page, go] = useRoute();
  const sourceRoute = useSourceRoute();
  const agentsRoute = useAgentsRoute();
  const flowId = useFlowId();
  // A source's view had its address under Home (ADR 0032); it opens in Sources now, with Sources marked in the menu.
  const oldView = page === 'home' && sourceRoute.page === 'explore' ? sourceRoute.serverId : null;
  useEffect(() => { if (oldView) window.location.replace(exploreHref(oldView)); }, [oldView]);
  const [newOpen, setNewOpen] = useState(false);
  const [notice, setNotice] = useNotice();
  const currentId = state.status === 'ready' ? state.current.id : null;
  // The menu's count of what waits for approval belongs to the workspace open now.
  useEffect(() => { waitingChanged(); }, [currentId]);

  function onCreated(workspace: Workspace) {
    setNewOpen(false);
    created(workspace);
    setNotice(t('workspace.created', { name: workspace.name }));
    go('agents');
  }

  if (state.status === 'loading') {
    return <div className="page-state full" role="status"><Icon name="sync" /> {t('workspace.loading')}</div>;
  }
  if (state.status === 'error') {
    return (
      <div className="page-state full" role="alert">
        <div className="panel">
          <h1>{t('workspace.error.title')}</h1>
          <p>{t('workspace.error.body')}</p>
          <button type="button" className="btn primary" onClick={retry}>{t('workspace.retry')}</button>
        </div>
      </div>
    );
  }
  if (state.status === 'none') return <CreateWorkspacePage onCreated={onCreated} />;

  return (
    <div className="app">
      <AppHeader page={page} workspaces={state.workspaces} current={state.current}
        onSwitch={(workspace) => { setNotice(null); switchTo(workspace); }} onNewWorkspace={() => setNewOpen(true)} onOpenSwitcher={refresh}
        {...settings} />
      <p className="notice" role="status">{notice && <><Icon name="check" size={16} /> {notice}</>}</p>
      {/* A new key on switching remounts the page, so nothing from the previous workspace stays on screen. */}
      <main className="stage" key={state.current.id}>
        {/* Home stays empty (ADR 0035); flows have their own menu item (ADR 0043). */}
        {page === 'home' && !oldView && <HomePage />}
        {page === 'flows' && (flowId ? <FlowPage key={flowId} flowId={flowId} /> : <FlowsPage />)}
        {page === 'sources' && (sourceRoute.page === 'source'
          ? <SourcePage key={sourceRoute.sourceId} sourceId={sourceRoute.sourceId} />
          : <SourcesPage explore={sourceRoute.page === 'explore' ? sourceRoute.serverId : null}
            storage={sourceRoute.page === 'storage'} />)}
        {(page === 'agents' || page === 'skills') && <AgentsArea route={agentsRoute} />}
        {page === 'settings' && (
          <SettingsPage workspace={state.current} onSaved={updated} canDelete={state.workspaces.length > 1}
            onDeleted={(gone) => { deleted(gone.id); setNotice(t('workspace.deleted', { name: gone.name })); go('agents'); }} />
        )}
      </main>
      {/* Keyed by workspace, so a chat never follows the person into another workspace. */}
      <TugaChat key={`tuga-${state.current.id}`} workspaceName={state.current.name} />
      {newOpen && <NewWorkspaceDialog onClose={() => setNewOpen(false)} onCreated={onCreated} />}
    </div>
  );
}

/** Agents and the skills they follow: two tabs under the Agents menu item (ADR 0053). */
function AgentsArea({ route }: { route: AgentsRoute }) {
  switch (route.view) {
    case 'agent': return <AgentPage key={route.id} agentId={route.id} />;
    case 'skill': return <SkillPage key={route.id} skillId={route.id} />;
    case 'skills': return <SkillsPage creating={route.creating} />;
    default: return <AgentsPage />;
  }
}
