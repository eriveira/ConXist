import type { KnowledgeAnswer, KnowledgeChange, KnowledgeSettings, KnowledgeStatus } from '../domain/knowledge';
import { request } from './client';

const json = (method: string, body: unknown): RequestInit => ({
  method, headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body),
});

/** Knowledge search (ADR 0070): its settings, where the index stands, and answers. */
export const knowledgeApi = {
  settings: () => request<KnowledgeSettings>('/api/knowledge/settings'),
  saveSettings: (change: KnowledgeChange) => request<KnowledgeSettings>('/api/knowledge/settings', json('PUT', change)),
  status: () => request<KnowledgeStatus>('/api/knowledge/status'),
  searchSource: (sourceId: string, searched: boolean) =>
    request<void>(`/api/knowledge/sources/${encodeURIComponent(sourceId)}`, json('PUT', { searched })),
  reindex: () => request<void>('/api/knowledge/reindex', json('POST', {})),
  ask: (question: string, earlier: { fromPerson: boolean; text: string }[], signal?: AbortSignal) =>
    request<KnowledgeAnswer>('/api/knowledge/ask', { ...json('POST', { question, earlier }), signal }),
};
