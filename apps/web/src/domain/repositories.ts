/** A repository connection's view in Sources (ADR 0055): code, pull requests and commits, read live. */

export interface Repository {
  /** owner/name, as the host gives it: shown as text only. */
  fullName: string;
  privateRepository: boolean;
  defaultBranch: string;
  description: string;
}

export interface Repositories {
  repositories: Repository[];
  /** Where, on the host, a person changes which repositories ConXist may read. */
  chooseAddress: string;
}

export interface RepoEntry {
  name: string;
  path: string;
  folder: boolean;
  size: number;
}

export interface RepoFile {
  path: string;
  /** Null for a file that is not text. */
  text: string | null;
}

export interface PullSummary {
  number: number;
  title: string;
  /** open, closed or merged. */
  state: string;
  author: string;
  updatedAt: string;
}

export interface Pull extends PullSummary {
  into: string;
  from: string;
  body: string;
  additions: number;
  deletions: number;
  changedFiles: number;
}

export interface PullView {
  pull: Pull;
  diff: string;
}

export interface Commit {
  sha: string;
  message: string;
  author: string;
  date: string;
}

/** The folders above a path, top first: '' (the top), then 'src', 'src/reports'. */
export function crumbs(path: string): { name: string; path: string }[] {
  const parts = path.split('/').filter(Boolean);
  return parts.map((name, index) => ({ name, path: parts.slice(0, index + 1).join('/') }));
}

/** The folder a path sits in: '' for a file at the top. */
export function parentOf(path: string): string {
  const at = path.lastIndexOf('/');
  return at < 0 ? '' : path.slice(0, at);
}

/** A commit's first line, its title. */
export function headline(message: string): string {
  return message.split('\n', 1)[0];
}

/** A size people read: bytes, KB or MB. */
export function fileSize(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

/** The kind of a diff line, for its colour: added, removed, a hunk header, or context. */
export function diffLine(line: string): 'add' | 'del' | 'hunk' | 'ctx' {
  if (line.startsWith('+++') || line.startsWith('---') || line.startsWith('diff ') || line.startsWith('@@')) return 'hunk';
  if (line.startsWith('+')) return 'add';
  if (line.startsWith('-')) return 'del';
  return 'ctx';
}

/** The views that are a code host's repositories (ADR 0055, ADR 0057), with the host's name. */
const REPOSITORY_HOSTS: Record<string, string> = { github: 'GitHub', bitbucket: 'Bitbucket' };

export function repositoryHost(view: string | null | undefined): string | null {
  return view && Object.hasOwn(REPOSITORY_HOSTS, view) ? REPOSITORY_HOSTS[view] : null;
}
