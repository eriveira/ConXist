import type { Commit, PullSummary, PullView, RepoEntry, RepoFile, Repositories } from '../domain/repositories';
import { mcpPath, request } from './client';

/** A repository connection's view (ADR 0055): read live from its server, never kept. */
export const repositoryApi = {
  repositories: (serverId: string) => request<Repositories>(`${mcpPath(serverId)}/repo`),
  branches: (serverId: string, repo: string) =>
    request<string[]>(`${mcpPath(serverId)}/repo/branches?${new URLSearchParams({ repo })}`),
  folder: (serverId: string, repo: string, ref: string, path: string) =>
    request<RepoEntry[]>(`${mcpPath(serverId)}/repo/folder?${new URLSearchParams({ repo, ref, path })}`),
  file: (serverId: string, repo: string, ref: string, path: string) =>
    request<RepoFile>(`${mcpPath(serverId)}/repo/file?${new URLSearchParams({ repo, ref, path })}`),
  pulls: (serverId: string, repo: string, open: boolean) =>
    request<PullSummary[]>(`${mcpPath(serverId)}/repo/pulls?${new URLSearchParams({ repo, open: String(open) })}`),
  pull: (serverId: string, repo: string, number: number) =>
    request<PullView>(`${mcpPath(serverId)}/repo/pulls/${number}?${new URLSearchParams({ repo })}`),
  commits: (serverId: string, repo: string, ref: string) =>
    request<Commit[]>(`${mcpPath(serverId)}/repo/commits?${new URLSearchParams({ repo, ref })}`),
};
