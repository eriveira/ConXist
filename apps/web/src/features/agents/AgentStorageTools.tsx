import { useId, useState } from 'react';
import { Icon } from '../../components/Icon';
import { Pill } from '../../components/Pill';
import type { AgentDefinition } from '../../domain/agents';
import {
  type AgentStorageAccess, type AgentStorageSettings, folderPath, NO_STORAGE, storageFolderLabel, storageReaches,
  type StorageConnection, type StorageToolId,
} from '../../domain/storage';
import { useT } from '../../i18n/i18n';
import { STORAGE_SETTINGS_HREF } from '../../navigation';
import { McpLogo } from '../mcps/McpParts';
import { AgentToolGroup } from './AgentToolGroup';

/**
 * The workspace's own storage as the agent's tools (ADR 0037): the storage tools the workspace allows, and the folders
 * the agent may read and write, each inside one the workspace lets agents reach (Settings › Connections). Without a
 * folder the agent reaches nothing; a source's folder can only be read.
 */
export function AgentStorageTools({ draft, storage, settings, onChange, locked }: {
  draft: AgentDefinition; storage: StorageConnection; settings: AgentStorageSettings;
  onChange: (change: Partial<AgentDefinition>) => void; locked: boolean;
}) {
  const t = useT();
  const access = draft.storage ?? NO_STORAGE;
  const allowed = settings.tools.filter((tool) => tool.allowed);
  const gone = access.tools.filter((tool) => !allowed.some((each) => each.tool === tool));
  const set = (next: Partial<AgentStorageAccess>) => onChange({ storage: { ...access, ...next } });
  const toggle = (tool: StorageToolId) => set({
    tools: access.tools.includes(tool) ? access.tools.filter((each) => each !== tool) : [...access.tools, tool],
  });
  const writes = access.tools.some((tool) => tool === 'write_file' || tool === 'delete_file');
  if (allowed.length === 0 && access.tools.length === 0) return null;

  return (
    <AgentToolGroup mark={<McpLogo name="R2" icon={null} size="sm" />}
      title={<>{storage.name} <Pill tone="info">{t('agent.storage.kind')}</Pill></>}
      picked={access.tools.length} total={allowed.length}
      changing={access.tools.filter((tool) => tool === 'write_file' || tool === 'delete_file').length}
      startOpen={access.tools.length > 0} locked={locked}>
      {allowed.map((tool) => (
        <label key={tool.tool}>
          <input type="checkbox" checked={access.tools.includes(tool.tool)} onChange={() => toggle(tool.tool)} />
          <span className="grow">
            <b>{t(`storage.tool.${tool.tool}`)}</b>
            <small>{t(`storage.tool.${tool.tool}.about`)}</small>
          </span>
          {tool.changesThings ? <Pill tone="preview">{t('mcp.tool.changes')}</Pill> : <Pill tone="live">{t('agent.tool.readOnly')}</Pill>}
        </label>
      ))}
      {gone.map((tool) => (
        <p key={tool} className="alert error">
          <Icon name="alert" /> <span className="grow">{t('agent.storage.toolGone', { tool: t(`storage.tool.${tool}`) })}</span>
          <button type="button" className="link" onClick={() => toggle(tool)}>{t('agent.tools.remove')}</button>
        </p>
      ))}
      {access.tools.length > 0 && (
        <div className="agent-folders">
          <FolderPicks kind="read" settings={settings} folders={access.read} onChange={(read) => set({ read })} />
          {writes && <FolderPicks kind="write" settings={settings} folders={access.write} onChange={(write) => set({ write })} />}
          <p className="hint">
            {t('agent.storage.foldersHint')} <a href={STORAGE_SETTINGS_HREF}>{t('agent.storage.settings')}</a>.
          </p>
        </div>
      )}
    </AgentToolGroup>
  );
}

/** The folders the agent picked to read or to write, as chips, and a field to add one inside the workspace's. */
function FolderPicks({ kind, settings, folders, onChange }: {
  kind: 'read' | 'write'; settings: AgentStorageSettings; folders: string[]; onChange: (folders: string[]) => void;
}) {
  const t = useT();
  const id = useId();
  const [typed, setTyped] = useState('');
  const write = kind === 'write';
  const path = folderPath(typed);
  const fits = path !== '' && storageReaches(settings, path, write);
  const offered = settings.folders.filter((folder) => !folders.includes(folder.path) && (!write || (folder.writable && !folder.source)));

  function add() {
    if (!fits || folders.includes(path)) return;
    onChange([...folders, path]);
    setTyped('');
  }

  return (
    <div className="folder-picks">
      <span className="folder-picks-label" id={`${id}-label`}>{t(write ? 'agent.storage.write' : 'agent.storage.read')}</span>
      <ul className="chips" aria-labelledby={`${id}-label`}>
        {folders.map((folder) => {
          const label = storageFolderLabel(settings, folder);
          const reached = storageReaches(settings, folder, write);
          return (
            <li key={folder} className={reached ? 'chip' : 'chip error'}>
              {!reached && <Icon name="alert" size={14} />}
              <span className={label === folder ? 'mono' : undefined}>{label}</span>
              <button type="button" className="chip-x" aria-label={t('agent.storage.removeFolder', { name: label })}
                onClick={() => onChange(folders.filter((each) => each !== folder))}><Icon name="close" size={12} /></button>
            </li>
          );
        })}
        {folders.length === 0 && <li className="muted">{t('agent.storage.noFolder')}</li>}
      </ul>
      <div className="folder-add">
        <label className="sr-only" htmlFor={id}>{t(write ? 'agent.storage.addWrite' : 'agent.storage.addRead')}</label>
        <input id={id} type="text" list={`${id}-list`} value={typed} autoComplete="off" spellCheck={false}
          placeholder={t('agent.storage.addPlaceholder')} aria-invalid={(path !== '' && !fits) || undefined}
          aria-describedby={path !== '' && !fits ? `${id}-why` : undefined}
          onChange={(event) => setTyped(event.target.value)}
          onKeyDown={(event) => { if (event.key === 'Enter') { event.preventDefault(); add(); } }} />
        <datalist id={`${id}-list`}>
          {offered.map((folder) => <option key={folder.path} value={folder.path}>{storageFolderLabel(settings, folder.path)}</option>)}
        </datalist>
        <button type="button" className="btn sm" disabled={!fits} onClick={add}>{t('agent.storage.add')}</button>
      </div>
      {path !== '' && !fits && (
        <small id={`${id}-why`} className="hint error-text">{t(write ? 'agent.storage.notWritable' : 'agent.storage.notReachable')}</small>
      )}
    </div>
  );
}
