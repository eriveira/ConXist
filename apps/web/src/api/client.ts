import type {
  AgentStorageSettings, FileReading, FolderReading, IfExists, R2BucketChoice, R2Form, R2Key, StorageConnection, StorageFileEntry, StorageFolder, StorageText, StorageToolId,
} from '../domain/storage';
import type {
  CapturedDocument, ConnectedPlaudAccount, DocumentView, PlaudSignIn, Provider, ProviderId, RecorderConnection, SignInStart, Source, SyncResult, SyncRun,
} from '../domain/model';
import type { MeetingChanges } from '../domain/meetingEdits';
import type { RecordingList } from '../domain/recordings';
import type { Workspace } from '../domain/workspaces';
import type { Me } from '../domain/session';
import type {
  ApiConnection, ApiImport, ApiToolDraft, ApiTry, Integration, IntegrationCheck,
} from '../domain/integrations';
import type { ConnectionRole, McpCatalogue, McpCheck, McpConnection, McpServer } from '../domain/mcps';
import type { PlaudMeetingsPage, PlaudNote, PlaudTranscript } from '../domain/plaud';
import type { ConnectionCheck, LlmProvider, LlmProviders, OfferedModels } from '../domain/settings';
import type { RunLimits } from '../domain/runLimits';
import type { Guardrails, GuardrailsChange } from '../domain/guardrails';
import type { ChatLine, TugaAnswer, TugaChange, TugaFileChange, TugaSettings } from '../domain/tuga';
import type { AgentDraft, DraftingChange, DraftingSettings, SkillDraft } from '../domain/drafting';
import type { Variable } from '../domain/variables';
import type { Agent, AgentModel, AgentDefinition, AgentSummary, AgentUse, AgentToolInfo, AgentToolUse, AgentVersion, ConxistToolSwitch } from '../domain/agents';
import type { Skill, SkillDefinition, SkillSummary, SkillVersion } from '../domain/skills';
import type { TestRunResult, TestRunStatus } from '../domain/testRuns';
import type { FlowDraft, FlowSummary, FlowView } from '../domain/flows';
import type { GateView, RunSummary, RunView, WaitingGate } from '../domain/flowRuns';
import type { VersionSummary, VersionView } from '../domain/flowVersions';

/** A request the API refused. `detail` is plain language written for the person using the app. */
export class ApiError extends Error {
  constructor(readonly status: number, readonly code: string | null, readonly detail: string | null) {
    super(detail ?? `Request failed with status ${status}`);
  }
}

/** Every request acts for this workspace; the API refuses workspace data without it. */
const WORKSPACE_HEADER = 'X-Workspace-Id';
let currentWorkspace: string | null = null;

/** Names the workspace that later requests act for, or none. */
export function setRequestWorkspace(workspaceId: string | null): void {
  currentWorkspace = workspaceId;
}

/** The workspace requests act for now, or null. */
export function requestWorkspace(): string | null {
  return currentWorkspace;
}

/** Called when the API says no one is signed in any more (ADR 0063), so the app can show its sign-in page. */
let onSignedOut: () => void = () => {};

export function whenSignedOut(listener: () => void): void {
  onSignedOut = listener;
}

const NOT_SIGNED_IN = 'sign-in.required';
const ME = '/api/auth/me';

export async function request<T>(path: string, init: RequestInit = {}): Promise<T> {
  const headers = new Headers(init.headers);
  if (currentWorkspace) headers.set(WORKSPACE_HEADER, currentWorkspace);
  const response = await fetch(path, { ...init, headers });
  if (!response.ok) {
    const problem = await problemOf(response);
    if (response.status === 401 && problem.code === NOT_SIGNED_IN && path !== ME) onSignedOut();
    throw new ApiError(response.status, problem.code, problem.detail);
  }
  if (response.status === 204) return undefined as T;
  return (await response.json()) as T;
}

/** A file the API sends as an attachment, as a Blob for the browser to save. */
async function download(path: string): Promise<Blob> {
  const headers = new Headers();
  if (currentWorkspace) headers.set(WORKSPACE_HEADER, currentWorkspace);
  const response = await fetch(path, { headers });
  if (!response.ok) {
    const problem = await problemOf(response);
    if (response.status === 401 && problem.code === NOT_SIGNED_IN) onSignedOut();
    throw new ApiError(response.status, problem.code, problem.detail);
  }
  return response.blob();
}

async function problemOf(response: Response): Promise<{ code: string | null; detail: string | null }> {
  try {
    const body = (await response.json()) as { code?: unknown; detail?: unknown };
    return {
      code: typeof body.code === 'string' ? body.code : null,
      detail: typeof body.detail === 'string' ? body.detail : null,
    };
  } catch {
    return { code: null, detail: null };
  }
}

function postJson<T>(path: string, body: unknown): Promise<T> {
  return request<T>(path, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  });
}

export interface NewSource {
  provider: ProviderId;
  name: string;
  accountLabel?: string;
}

export interface PlaudAccountLink {
  signInId: string;
  /** Plaud recordings the person picked to import now. */
  recordingIds: string[];
  /** Whether recordings made from now on come in on their own. */
  importNew: boolean;
  includeSummaries: boolean;
}

export interface DateRange {
  /** YYYY-MM-DD, or empty for no limit. */
  from: string;
  to: string;
}

export interface NewWorkspace {
  name: string;
  description: string;
}

function putJson<T>(path: string, body: unknown): Promise<T> {
  return request<T>(path, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  });
}

export interface NewAgent {
  name: string;
}

const flowPath = (flowId: string) => `/api/flows/${encodeURIComponent(flowId)}`;
const agentPath = (agentId: string) => `/api/agents/${encodeURIComponent(agentId)}`;
const skillPath = (skillId: string) => `/api/skills/${encodeURIComponent(skillId)}`;

function integrationPath(id: string): string {
  return `/api/integrations/${encodeURIComponent(id)}`;
}

export function mcpPath(serverId: string): string {
  return `/api/mcps/${encodeURIComponent(serverId)}`;
}

export const api = {
  /** Who is signed in; an ApiError with status 401 when no one is. */
  me: () => request<Me>(ME),
  signInProviders: () => request<string[]>('/api/auth/providers'),
  signOut: () => request<void>('/api/auth/sign-out', { method: 'POST' }),
  workspaces: () => request<Workspace[]>('/api/workspaces'),
  createWorkspace: (workspace: NewWorkspace) => postJson<Workspace>('/api/workspaces', workspace),
  /** A new name and description for a workspace; names stay unique. */
  updateWorkspace: (workspaceId: string, workspace: NewWorkspace) =>
    putJson<Workspace>(`/api/workspaces/${encodeURIComponent(workspaceId)}`, workspace),
  /** Deletes the workspace and everything in it for good; `name` is what the person typed to confirm. */
  deleteWorkspace: (workspaceId: string, name: string) =>
    request<void>(`/api/workspaces/${encodeURIComponent(workspaceId)}`, {
      method: 'DELETE', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ name }),
    }),
  runLimits: () => request<RunLimits>('/api/run-limits'),
  saveRunLimits: (limits: RunLimits) => putJson<RunLimits>('/api/run-limits', limits),
  guardrails: () => request<Guardrails>('/api/guardrails'),
  saveGuardrails: (change: GuardrailsChange) => putJson<Guardrails>('/api/guardrails', change),
  tuga: () => request<TugaSettings>('/api/tuga'),
  saveTuga: (change: TugaChange) => putJson<TugaSettings>('/api/tuga', change),
  /** Sends the chat so far, ending with the person's new message; nothing of it is kept. */
  askTuga: (messages: ChatLine[], signal?: AbortSignal) => request<TugaAnswer>('/api/tuga/chat', {
    method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ messages }), signal,
  }),
  /** Makes a change Tuga proposed, now that the person pressed for it (ADR 0041); checked again as if new. */
  applyTugaChange: (change: TugaFileChange) =>
    postJson<{ tool: string; path: string }>('/api/tuga/changes', { tool: change.tool, path: change.path, text: change.text, replaces: change.replaces, token: change.token }),
  drafting: () => request<DraftingSettings>('/api/tuga/drafting'),
  saveDrafting: (change: DraftingChange) => putJson<DraftingSettings>('/api/tuga/drafting', change),
  /** Tuga drafts an agent from a name and a brief; nothing is created. */
  draftAgent: (name: string, brief: string, signal?: AbortSignal) => request<AgentDraft>('/api/tuga/drafting/agent', {
    method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ name, brief }), signal,
  }),
  /** Tuga drafts a skill from a name and a brief; nothing is created. */
  draftSkill: (name: string, brief: string, signal?: AbortSignal) => request<SkillDraft>('/api/tuga/drafting/skill', {
    method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ name, brief }), signal,
  }),
  variables: () => request<Variable[]>('/api/variables'),
  addVariable: (variable: Omit<Variable, 'id'>) => postJson<Variable>('/api/variables', variable),
  changeVariable: (id: string, variable: Omit<Variable, 'id'>) =>
    putJson<Variable>(`/api/variables/${encodeURIComponent(id)}`, variable),
  removeVariable: (id: string) => request<void>(`/api/variables/${encodeURIComponent(id)}`, { method: 'DELETE' }),
  mcps: () => request<McpServer[]>('/api/mcps'),
  /** The servers ConXist supports, for the Add list (ADR 0030). */
  supportedMcps: () => request<McpCatalogue>('/api/mcps/supported'),
  plaudMeetings: (serverId: string, page: number) =>
    request<PlaudMeetingsPage>(`${mcpPath(serverId)}/plaud/meetings?page=${page}`),
  plaudNotes: (serverId: string, fileId: string) =>
    request<PlaudNote[]>(`${mcpPath(serverId)}/plaud/meetings/${encodeURIComponent(fileId)}/notes`),
  plaudTranscript: (serverId: string, fileId: string, cursor: string | null) =>
    request<PlaudTranscript>(`${mcpPath(serverId)}/plaud/meetings/${encodeURIComponent(fileId)}/transcript${
      cursor ? `?cursor=${encodeURIComponent(cursor)}` : ''}`),
  mcp: (serverId: string) => request<McpServer>(mcpPath(serverId)),
  /** Checks the address and finds how to sign in; with a token, checks it. `serverId` signs an added server in again. */
  startMcpConnection: (start: { address?: string; token?: string; serverId?: string }) =>
    postJson<McpConnection>('/api/mcps/connections', start),
  mcpConnection: (connectionId: string) => request<McpConnection>(`/api/mcps/connections/${encodeURIComponent(connectionId)}`),
  addMcp: (connectionId: string, name: string, allowedTools: string[]) =>
    postJson<McpServer>('/api/mcps', { connectionId, name, allowedTools }),
  updateMcp: (serverId: string, name: string, allowedTools: string[]) =>
    putJson<McpServer>(mcpPath(serverId), { name, allowedTools }),
  /** Gives the connection exactly these roles (ADR 0032). */
  setMcpRoles: (serverId: string, roles: ConnectionRole[]) => putJson<McpServer>(`${mcpPath(serverId)}/roles`, { roles }),
  /** The workspace's storage, or undefined while it keeps files in ConXist (ADR 0033). */
  storage: () => request<StorageConnection | undefined>('/api/storage'),
  checkStorage: (form: R2Form) => postJson<void>('/api/storage/check', form),
  storageBuckets: (key: R2Key) => postJson<R2BucketChoice>('/api/storage/r2/buckets', key),
  reachStorageBucket: (key: R2Key, bucket: string) => postJson<void>('/api/storage/r2/bucket', { ...key, bucket }),
  connectStorage: (form: R2Form, replace: boolean) => putJson<StorageConnection>('/api/storage', { ...form, replace }),
  testStorage: () => postJson<StorageConnection>('/api/storage/test', {}),
  disconnectStorage: () => request<void>('/api/storage', { method: 'DELETE' }),
  /** One page of a folder of the workspace's own in its storage (ADR 0036); "" is the folder itself. */
  storageFolder: (path: string, cursor: string | null) => {
    const query = new URLSearchParams({ path });
    if (cursor) query.set('cursor', cursor);
    return request<StorageFolder>(`/api/storage/files?${query.toString()}`);
  },
  storageText: (path: string) => request<StorageText>(`/api/storage/files/text?${new URLSearchParams({ path }).toString()}`),
  /** The file as it is kept, for the browser to save. */
  storageDownload: (path: string) => download(`/api/storage/files/download?${new URLSearchParams({ path }).toString()}`),
  /** Puts a file in a folder as it is; ConXist does not read it. */
  /** What agents may do in the workspace's storage (ADR 0037). */
  agentStorage: () => request<AgentStorageSettings>('/api/storage/agents'),
  setAgentStorageTools: (tools: StorageToolId[]) => putJson<AgentStorageSettings>('/api/storage/agents/tools', { tools }),
  /** The storage tools Tuga may use (ADR 0040); writing and deleting only where a person lets it (ADR 0041). */
  setTugaStorageTools: (tools: StorageToolId[]) => putJson<AgentStorageSettings>('/api/storage/agents/tuga-tools', { tools }),
  setAgentStorageFolder: (path: string, writable: boolean) =>
    putJson<AgentStorageSettings>('/api/storage/agents/folders', { path, writable }),
  /** Lets Tuga write in a folder agents may write to, or stops it (ADR 0041). */
  setTugaStorageFolder: (path: string, on: boolean) =>
    putJson<AgentStorageSettings>('/api/storage/agents/tuga-folders', { path, on }),
  removeAgentStorageFolder: (path: string) =>
    request<AgentStorageSettings>(`/api/storage/agents/folders?${new URLSearchParams({ path }).toString()}`, { method: 'DELETE' }),
  /** The folders of the workspace's storage agents can read (ADR 0038), such as to pick one in a flow (ADR 0045). */
  readingFolders: () => request<{ folder: string; name: string }[]>('/api/storage/reading'),
  /** "Agents can read" for a folder of the workspace's storage (ADR 0038). */
  setFolderReading: (folder: string, on: boolean) => putJson<FolderReading>('/api/storage/reading', { folder, on }),
  setFileReading: (path: string, on: boolean) => putJson<FileReading>('/api/storage/reading/file', { path, on }),
  storageUpload: (folder: string, file: File, ifExists: IfExists) => {
    const form = new FormData();
    form.append('file', file);
    form.append('folder', folder);
    form.append('ifExists', ifExists);
    return request<StorageFileEntry>('/api/storage/files', { method: 'POST', body: form });
  },
  checkMcp: (serverId: string) => postJson<McpCheck>(`${mcpPath(serverId)}/check`, {}),
  /** Fetches the image at this address once and shows it as the server's logo. */
  useMcpLogo: (serverId: string, address: string) => putJson<McpServer>(`${mcpPath(serverId)}/logo`, { address }),
  /** Keeps an uploaded file (a data: address) as the server's logo. */
  uploadMcpLogo: (serverId: string, image: string) => putJson<McpServer>(`${mcpPath(serverId)}/logo`, { image }),
  /** Goes back to the logo ConXist found. */
  dropMcpLogo: (serverId: string) => request<McpServer>(`${mcpPath(serverId)}/logo`, { method: 'DELETE' }),
  /** Moves a server to the address of the same service its connection reached, keeping its sign-in. */
  /** Gives the connection the Repository role, reading the code host its connection reached (ADR 0065). */
  addMcpRepository: (serverId: string, connectionId: string, allowedTools: string[]) =>
    postJson<McpServer>(`${mcpPath(serverId)}/repository`, { connectionId, allowedTools }),
  mcpSignedIn: (serverId: string, connectionId: string) =>
    postJson<McpServer>(`${mcpPath(serverId)}/credential`, { connectionId }),
  removeMcp: (serverId: string) => request<void>(mcpPath(serverId), { method: 'DELETE' }),
  integrations: () => request<Integration[]>('/api/integrations'),
  integration: (id: string) => request<Integration>(integrationPath(id)),
  /** Checks the sign-in with the API, then saves it with no tools yet. */
  addIntegration: (connection: ApiConnection) => postJson<Integration>('/api/integrations', connection),
  /** A new connection; an empty secret keeps the stored one. */
  editIntegration: (id: string, connection: ApiConnection) => putJson<Integration>(integrationPath(id), connection),
  checkIntegration: (id: string) => postJson<IntegrationCheck>(`${integrationPath(id)}/check`, {}),
  /** Imports an OpenAPI description by its address, or the text of a file the person picked. */
  importDescription: (id: string, from: { address: string } | { text: string }) =>
    postJson<ApiImport>(`${integrationPath(id)}/import`, from),
  allowIntegrationTools: (id: string, allowedTools: string[]) =>
    putJson<Integration>(`${integrationPath(id)}/allowed`, { allowedTools }),
  addIntegrationTool: (id: string, tool: ApiToolDraft) => postJson<Integration>(`${integrationPath(id)}/tools`, tool),
  updateIntegrationTool: (id: string, name: string, tool: ApiToolDraft) =>
    putJson<Integration>(`${integrationPath(id)}/tools/${encodeURIComponent(name)}`, tool),
  removeIntegrationTool: (id: string, name: string) =>
    request<Integration>(`${integrationPath(id)}/tools/${encodeURIComponent(name)}`, { method: 'DELETE' }),
  /** Sends one real call of a tool, saved or not; nothing is kept. */
  tryIntegrationTool: (id: string, tool: ApiToolDraft, inputs: Record<string, unknown>) =>
    postJson<ApiTry>(`${integrationPath(id)}/try`, { tool, inputs }),
  /** Fetches the image at this address once, or keeps an uploaded file (a data: address), as the API's logo. */
  setIntegrationLogo: (id: string, logo: { address: string } | { image: string }) =>
    putJson<Integration>(`${integrationPath(id)}/logo`, logo),
  dropIntegrationLogo: (id: string) => request<Integration>(`${integrationPath(id)}/logo`, { method: 'DELETE' }),
  removeIntegration: (id: string) => request<void>(integrationPath(id), { method: 'DELETE' }),
  llmProviders: () => request<LlmProviders>('/api/llm-providers'),
  /** The provider's default model, where agents that switch to it start; agents already made keep their own pick. */
  setDefaultModel: (pick: AgentModel) => putJson<LlmProviders>('/api/llm-providers/default', pick),
  /** The provider new blank agents start on, at its default model. */
  startNewAgentsOn: (provider: string) => putJson<LlmProviders>('/api/llm-providers/new-agents', { provider }),
  /** Every model the provider offers; `refresh` asks the provider now instead of using the list the API kept. */
  offeredModels: (provider: string, refresh = false) =>
    request<OfferedModels>(`/api/llm-providers/${encodeURIComponent(provider)}/models${refresh ? '?refresh=true' : ''}`),
  /** Ticks or unticks a model for this workspace. */
  allowModel: (provider: string, model: string, allowed: boolean) =>
    putJson<OfferedModels>(`/api/llm-providers/${encodeURIComponent(provider)}/models/${encodeURIComponent(model)}`,
      { allowed }),
  /** Checks the key with the provider, then saves it encrypted as this workspace's own. The key is never sent back. */
  connectProvider: (provider: string, apiKey: string) =>
    putJson<LlmProvider>(`/api/llm-providers/${encodeURIComponent(provider)}/key`, { apiKey }),
  /** Asks the provider now with the workspace's key. */
  testProvider: (provider: string) =>
    request<ConnectionCheck>(`/api/llm-providers/${encodeURIComponent(provider)}/test`, { method: 'POST' }),
  /** Forgets this workspace's own key for the provider. */
  disconnectProvider: (provider: string) =>
    request<LlmProviders>(`/api/llm-providers/${encodeURIComponent(provider)}/key`, { method: 'DELETE' }),
  providers: () => request<Provider[]>('/api/providers'),
  sources: () => request<Source[]>('/api/sources'),
  documents: (sourceId: string) => request<CapturedDocument[]>(`/api/sources/${sourceId}/documents`),
  document: (sourceId: string, documentId: string) =>
    request<DocumentView>(`/api/sources/${encodeURIComponent(sourceId)}/documents/${encodeURIComponent(documentId)}`),
  /** Corrects a recorded meeting in ConXist only; Plaud keeps the original. */
  editMeeting: (sourceId: string, documentId: string, changes: MeetingChanges) =>
    request<DocumentView>(`/api/sources/${encodeURIComponent(sourceId)}/documents/${encodeURIComponent(documentId)}/meeting`, {
      method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(changes),
    }),
  restoreMeeting: (sourceId: string, documentId: string, editedAt: string) =>
    postJson<DocumentView>(`/api/sources/${encodeURIComponent(sourceId)}/documents/${encodeURIComponent(documentId)}/restore`, { editedAt }),
  /** Removes it from ConXist only; a deleted recording is not imported again. */
  deleteDocument: (sourceId: string, documentId: string) =>
    request<void>(`/api/sources/${encodeURIComponent(sourceId)}/documents/${encodeURIComponent(documentId)}`, { method: 'DELETE' }),
  /** `all` also returns checks that found nothing new. */
  syncs: (sourceId: string, all: boolean) =>
    request<SyncRun[]>(`/api/sources/${encodeURIComponent(sourceId)}/syncs${all ? '?all=true' : ''}`),
  addSource: (source: NewSource) => postJson<Source>('/api/sources', source),
  startPlaudSignIn: () => request<SignInStart>('/api/recorders/plaud/sign-ins', { method: 'POST' }),
  plaudConnectedAccounts: () => request<ConnectedPlaudAccount[]>('/api/recorders/plaud/connected-accounts'),
  plaudSignInFromConnection: (connectionId: string) => postJson<PlaudSignIn>('/api/recorders/plaud/sign-ins/from-connection', { connectionId }),
  plaudSignIn: (signInId: string) => request<PlaudSignIn>(`/api/recorders/plaud/sign-ins/${encodeURIComponent(signInId)}`),
  plaudRecordings: (signInId: string, range: DateRange) => {
    const query = new URLSearchParams();
    if (range.from) query.set('from', range.from);
    if (range.to) query.set('to', range.to);
    const suffix = query.size ? `?${query.toString()}` : '';
    return request<RecordingList>(`/api/recorders/plaud/sign-ins/${encodeURIComponent(signInId)}/recordings${suffix}`);
  },
  connectPlaudAccount: (sourceId: string, link: PlaudAccountLink) =>
    postJson<RecorderConnection>(`/api/sources/${sourceId}/plaud-account`, link),
  signInAgain: (sourceId: string, signInId: string) =>
    postJson<RecorderConnection>(`/api/sources/${sourceId}/plaud-account/sign-in`, { signInId }),
  plaudConnections: () => request<RecorderConnection[]>('/api/recorders/plaud/connections'),
  /** The workspace's flows (ADR 0043). */
  flows: () => request<FlowSummary[]>('/api/flows'),
  createFlow: (name: string, description: string) => postJson<FlowView>('/api/flows', { name, description }),
  flow: (flowId: string) => request<FlowView>(flowPath(flowId)),
  /** Saves the name, what it does and the drawing, if the flow is still at `revision` (409 flow.changed). */
  saveFlow: (flowId: string, revision: number, draft: FlowDraft) =>
    putJson<FlowView>(flowPath(flowId), { revision, name: draft.name, description: draft.description, draft: draft.graph }),
  deleteFlow: (flowId: string, revision: number) =>
    request<void>(`${flowPath(flowId)}?revision=${revision}`, { method: 'DELETE' }),
  /**
   * Runs the flow now on each source's newest item (ADR 0054): its live version, or the saved draft when `draft` is
   * true (ADR 0058). The run goes on after the page closes.
   */
  runFlow: (flowId: string, draft = false) =>
    postJson<RunView>(`${flowPath(flowId)}/runs${draft ? '?draft=true' : ''}`, {}),
  /** Keeps the draft, at `revision`, as the next version, which goes live (ADR 0058). */
  publishFlow: (flowId: string, revision: number, note: string) =>
    postJson<FlowView>(`${flowPath(flowId)}/publish`, { revision, note }),
  flowVersions: (flowId: string) => request<VersionSummary[]>(`${flowPath(flowId)}/versions`),
  flowVersion: (flowId: string, version: number) => request<VersionView>(`${flowPath(flowId)}/versions/${version}`),
  /** Puts a version's drawing into the draft, if the draft is still at `revision`. Nothing is published. */
  restoreFlowVersion: (flowId: string, version: number, revision: number) =>
    postJson<FlowView>(`${flowPath(flowId)}/versions/${version}/restore`, { revision }),
  flowRuns: (flowId: string) => request<RunSummary[]>(`${flowPath(flowId)}/runs`),
  /** One run, with only the log lines after `after`, so the app can follow it live. */
  flowRun: (flowId: string, runId: string, after = 0) =>
    request<RunView>(`${flowPath(flowId)}/runs/${encodeURIComponent(runId)}?after=${after}`),
  continueFlowRun: (flowId: string, runId: string) =>
    postJson<RunView>(`${flowPath(flowId)}/runs/${encodeURIComponent(runId)}/continue`, {}),
  stopFlowRun: (flowId: string, runId: string) =>
    request<void>(`${flowPath(flowId)}/runs/${encodeURIComponent(runId)}/stop`, { method: 'POST' }),
  /** A gate of a run, with what came into it, for the person who checks it (ADR 0059). */
  flowGate: (flowId: string, runId: string, boxId: string) =>
    request<GateView>(`${flowPath(flowId)}/runs/${encodeURIComponent(runId)}/gates/${encodeURIComponent(boxId)}`),
  /** Approves what came into a gate, or the person's edit of it, or rejects it with a reason; the run goes on. */
  answerFlowGate: (flowId: string, runId: string, boxId: string,
    answer: { decision: 'APPROVE'; text?: string } | { decision: 'REJECT'; reason?: string }) =>
    postJson<void>(`${flowPath(flowId)}/runs/${encodeURIComponent(runId)}/gates/${encodeURIComponent(boxId)}`, answer),
  /** Every gate of the workspace asking a person, oldest first: the Waiting for approval list. */
  waitingForApproval: () => request<WaitingGate[]>('/api/flows/waiting'),
  /** What one box of a run gave the next: customer data, shown to the person only. */
  flowRunAnswer: (flowId: string, runId: string, boxId: string) =>
    request<{ text: string }>(`${flowPath(flowId)}/runs/${encodeURIComponent(runId)}/boxes/${encodeURIComponent(boxId)}/answer`),
  agents: () => request<AgentSummary[]>('/api/agents'),
  agentTools: () => request<AgentToolInfo[]>('/api/agents/tools'),
  agentToolUses: () => request<AgentToolUse[]>('/api/agents/tools/uses'),
  /** Which of ConXist's own tools agents may pick and Tuga reads with (ADR 0040). */
  conxistToolSwitches: () => request<ConxistToolSwitch[]>('/api/agents/tools/switches'),
  setConxistToolSwitch: (tool: string, agents: boolean, tuga: boolean) =>
    putJson<ConxistToolSwitch[]>(`/api/agents/tools/switches/${encodeURIComponent(tool)}`, { agents, tuga }),
  createAgent: (agent: NewAgent) => postJson<Agent>('/api/agents', agent),
  agent: (agentId: string) => request<Agent>(agentPath(agentId)),
  /** Saves the draft only if the agent is still at `revision`; a 409 means it changed elsewhere. */
  saveAgentDraft: (agentId: string, revision: number, draft: AgentDefinition) =>
    putJson<Agent>(`${agentPath(agentId)}/draft`, { revision, draft }),
  publishAgent: (agentId: string, revision: number) => postJson<Agent>(`${agentPath(agentId)}/publish`, { revision }),
  agentVersion: (agentId: string, number: number) => request<AgentVersion>(`${agentPath(agentId)}/versions/${number}`),
  restoreAgentVersion: (agentId: string, number: number, revision: number) =>
    postJson<Agent>(`${agentPath(agentId)}/versions/${number}/restore`, { revision }),
  archiveAgent: (agentId: string, revision: number) => postJson<Agent>(`${agentPath(agentId)}/archive`, { revision }),
  unarchiveAgent: (agentId: string, revision: number) => postJson<Agent>(`${agentPath(agentId)}/unarchive`, { revision }),
  /** What uses the agent; while anything does, the API refuses to delete it. */
  agentUses: (agentId: string) => request<AgentUse[]>(`${agentPath(agentId)}/uses`),
  /** Deletes the agent and all its versions for good, if it is still at `revision` and nothing uses it. */
  deleteAgent: (agentId: string, revision: number) =>
    request<void>(`${agentPath(agentId)}?revision=${revision}`, { method: 'DELETE' }),
  skills: () => request<SkillSummary[]>('/api/skills'),
  createSkill: (name: string) => postJson<Skill>('/api/skills', { name }),
  /** Reads a SKILL.md into a new draft to check before publishing. */
  importSkill: (markdown: string) => postJson<Skill>('/api/skills/import', { markdown }),
  skill: (skillId: string) => request<Skill>(skillPath(skillId)),
  saveSkillDraft: (skillId: string, revision: number, draft: SkillDefinition) =>
    putJson<Skill>(`${skillPath(skillId)}/draft`, { revision, draft }),
  publishSkill: (skillId: string, revision: number, note: string) =>
    postJson<Skill>(`${skillPath(skillId)}/publish`, { revision, note }),
  skillVersion: (skillId: string, number: number) => request<SkillVersion>(`${skillPath(skillId)}/versions/${number}`),
  restoreSkillVersion: (skillId: string, number: number, revision: number) =>
    postJson<Skill>(`${skillPath(skillId)}/versions/${number}/restore`, { revision }),
  archiveSkill: (skillId: string, revision: number) => postJson<Skill>(`${skillPath(skillId)}/archive`, { revision }),
  unarchiveSkill: (skillId: string, revision: number) => postJson<Skill>(`${skillPath(skillId)}/unarchive`, { revision }),
  /** The agents that follow the skill in their draft or live version. */
  skillUses: (skillId: string) => request<AgentUse[]>(`${skillPath(skillId)}/uses`),
  /** Deletes the skill and all its versions for good, if it is still at `revision` and no agent follows it. */
  deleteSkill: (skillId: string, revision: number) =>
    request<void>(`${skillPath(skillId)}?revision=${revision}`, { method: 'DELETE' }),
  testRunStatus: () => request<TestRunStatus>('/api/test-runs/status'),
  /** Runs the agent's saved draft once on one meeting; answers when the run is done. Nothing is kept. */
  startTestRun: (agentId: string, sourceId: string, meetingId: string) =>
    postJson<TestRunResult>(`${agentPath(agentId)}/test-runs`, { sourceId, meetingId }),
  /** Runs on text given for this run only: pasted, or read from a file in the browser. Nothing of it is kept. */
  startTestRunOnText: (agentId: string, given: { title: string; text: string }) =>
    postJson<TestRunResult>(`${agentPath(agentId)}/test-runs`, given),
  sync: (sourceId: string) => request<SyncResult>(`/api/sources/${sourceId}/sync`, { method: 'POST' }),
};

export type Api = typeof api;
