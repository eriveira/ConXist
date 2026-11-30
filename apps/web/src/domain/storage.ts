/** Where a workspace keeps its files (ADR 0033): one Cloudflare R2 bucket and a folder in it, or ConXist itself. */
export interface StorageConnection {
  id: string;
  kind: 'R2';
  name: string;
  accountId: string;
  bucket: string;
  /** Empty, or parts that each end in "/". */
  folder: string;
  /** The bucket and folder as people read it: acme-conxist/uploads/. */
  place: string;
  /** The access key ID's last 4 characters; the ID itself never comes back. */
  accessKeyEnding: string;
  /** The secret's last 4 characters; the secret itself never comes back. */
  keyEnding: string;
  addedAt: string;
  checkedAt: string;
}

/** What a person types to connect R2. */
export interface R2Form {
  accountId: string;
  bucket: string;
  folder: string;
  accessKeyId: string;
  secret: string;
}

/** The most each field takes, as the API does. */
export const R2_MAX = { accountId: 64, bucket: 63, folder: 300, accessKeyId: 128, secret: 200 } as const;

/** The folder as the API keeps it: no slash at either end, then one "/" after it; empty stays empty. */
export function tidyFolder(folder: string): string {
  const parts = folder.trim().replace(/^\/+|\/+$/g, '');
  return parts ? `${parts}/` : '';
}

/** The bucket and folder as people read it: acme-conxist/uploads/. */
export function placeOf(bucket: string, folder: string): string {
  return `${bucket.trim()}/${tidyFolder(folder)}`;
}

/** The field a refusal is about, so its message shows under that field. */
export function fieldOf(code: string | null): keyof R2Form | null {
  switch (code) {
    case 'storage.account': return 'accountId';
    case 'storage.bucket': case 'storage.r2-no-bucket': return 'bucket';
    case 'storage.folder': return 'folder';
    case 'storage.key': return 'accessKeyId';
    case 'storage.secret': case 'storage.r2-denied': case 'storage.r2-bad-key': return 'secret';
    default: return null;
  }
}

/** An R2 key as ConXist reads it from what a person pasted or typed; the bucket comes after it. */
export interface R2Key {
  accountId: string;
  accessKeyId: string;
  secret: string;
}

/** A bucket a key can see. */
export interface R2Bucket {
  name: string;
  createdAt: string | null;
}

/** The buckets a key can see; {@code listed} is false for a key made for one bucket, which can't list. */
export interface R2BucketChoice {
  listed: boolean;
  buckets: R2Bucket[];
}

/** What ConXist found in a paste; a part it did not find is empty. */
export interface PastedKey extends R2Key {
  /** The paste looks like an email address and holds no key. */
  looksLikeEmail: boolean;
}

const ACCOUNT_IN_ADDRESS = /https?:\/\/([0-9a-f]{32})\.(?:[a-z]{2,4}\.)?r2\.cloudflarestorage\.com/i;

/** The value right after a label such as "Access Key ID": the rest of its line, else the next non-empty line only. */
function after(text: string, label: RegExp, value: RegExp): string {
  const at = text.search(label);
  if (at < 0) return '';
  const lines = text.slice(at).replace(label, '').split('\n');
  const line = lines[0].trim() || lines.slice(1).find((each) => each.trim()) || '';
  const found = line.trim().match(value)?.[0] ?? '';
  return found === line.trim() ? found : '';
}

/**
 * Reads the account, access key ID and secret from what Cloudflare shows once after a token is made (owner,
 * 2026-11-29). Labels first ("Access Key ID", "Secret Access Key", "Account ID"), then the S3 address that holds the
 * account, then R2's own shapes: a 32-character hex access key ID and a 64-character hex secret. The token value
 * itself is not used. Nothing pasted leaves the browser except what this returns.
 */
export function readPastedKey(pasted: string): PastedKey {
  const text = pasted.trim();
  const accountId = text.match(ACCOUNT_IN_ADDRESS)?.[1]
    ?? after(text, /account\s*id\s*[:=]?/i, /[0-9a-f]{32}/i);
  let accessKeyId = after(text, /access\s*key\s*id\s*[:=]?/i, /[A-Za-z0-9]{16,128}/);
  let secret = after(text, /secret\s*access\s*key\s*[:=]?/i, /[^\s"',]{20,200}/);
  const words = text.replace(ACCOUNT_IN_ADDRESS, ' ').split(/[\s"',;]+/);
  if (!secret) secret = words.find((word) => /^[0-9a-f]{64}$/i.test(word)) ?? '';
  if (!accessKeyId) {
    accessKeyId = words.find((word) => /^[0-9a-f]{32}$/i.test(word) && word.toLowerCase() !== accountId.toLowerCase()) ?? '';
  }
  if (accessKeyId && accessKeyId === secret) accessKeyId = '';
  const found = Boolean(accountId || accessKeyId || secret);
  return { accountId, accessKeyId, secret, looksLikeEmail: !found && /\S+@\S+\.\S+/.test(text) };
}

/** The last 4 characters of a key part, all ConXist shows of it. */
export function endingOf(value: string): string {
  return value.slice(-4);
}

/** What a folder in the storage explorer is (ADR 0036): one of a source's, ConXist's own, or one the team made. */
export type FolderKind = 'SOURCE' | 'CONXIST' | 'OWN';

export interface StorageFolderEntry {
  name: string;
  /** Relative to the workspace's own folder, ending in "/". */
  path: string;
  kind: FolderKind;
  sourceId: string | null;
  /** The source's name, for a source's folder. */
  label: string | null;
  /** Agents can read it: ConXist reads the text of its files (ADR 0038). */
  reading: boolean;
}

/** The document a file holds, when ConXist put it there for a source and read its text. */
export interface StoredDocument {
  sourceId: string;
  sourceName: string;
  documentId: string;
  title: string;
}

export interface StorageFileEntry {
  name: string;
  path: string;
  size: number;
  changedAt: string | null;
  document: StoredDocument | null;
}

export interface StorageFolder {
  path: string;
  place: string;
  /** Set inside a source's folder. */
  source: StorageFolderEntry | null;
  /** False in ConXist's own folder: nothing is put there from the explorer. */
  writable: boolean;
  /** Agents can read this folder, so ConXist reads what is put here (ADR 0038). */
  reading: boolean;
  folders: StorageFolderEntry[];
  files: StorageFileEntry[];
  /** Continues the folder, or null on its last page. */
  next: string | null;
}

export interface StorageText {
  name: string;
  text: string;
  /** True when only the first 200 KB is shown. */
  cut: boolean;
}

export type IfExists = 'ask' | 'replace' | 'keep-both';

/** After turning "Agents can read" on or off for a folder (ADR 0038): how many files ConXist read, and couldn't. */
export interface FolderReading {
  folder: string;
  reading: boolean;
  read: number;
  unreadable: number;
}

/** A file after turning it on or off on its own. */
export interface FileReading {
  path: string;
  reading: boolean;
  documentId: string | null;
}

/** Whether a folder can have "Agents can read": any folder but the top and ConXist's own. */
export function canRead(path: string): boolean {
  return path !== '' && !path.startsWith('.conxist/');
}

/** ConXist's own folder, kept for memories and knowledge (ADR 0036). */
export const RESERVED_FOLDER = '.conxist/';

/** The files whose text the explorer shows (the API decides; this only hides a button it would refuse). */
const TEXT_EXTENSIONS = ['txt', 'md', 'markdown', 'csv', 'tsv', 'json', 'log', 'yaml', 'yml', 'xml', 'html', 'htm'];

export function showsText(name: string): boolean {
  const dot = name.lastIndexOf('.');
  return dot >= 0 && TEXT_EXTENSIONS.includes(name.slice(dot + 1).toLowerCase());
}

/** Each step from the workspace's folder down to this one: "a/b/" gives "a/" and "a/b/". */
export function crumbsOf(path: string): { name: string; path: string }[] {
  const parts = path.split('/').filter(Boolean);
  return parts.map((name, index) => ({ name, path: `${parts.slice(0, index + 1).join('/')}/` }));
}

/** A size as people read it: 18 KB, 1.8 MB. */
export function sizeOf(bytes: number, language: string): string {
  const format = (value: number, unit: string) =>
    `${new Intl.NumberFormat(language, { maximumFractionDigits: value < 10 ? 1 : 0 }).format(value)} ${unit}`;
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return format(bytes / 1024, 'KB');
  return format(bytes / (1024 * 1024), 'MB');
}

/** The storage tools agents may use (ADR 0037), by the names the workspace ticks them under. */
export const STORAGE_TOOLS = ['list_files', 'read_file', 'write_file', 'delete_file'] as const;
export type StorageToolId = (typeof STORAGE_TOOLS)[number];

/** A storage tool in Settings: whether agents may use it, and which agents do. */
export interface AgentStorageTool {
  tool: StorageToolId;
  allowed: boolean;
  changesThings: boolean;
  usedBy: string[];
  /**
   * Tuga may use it in the chat (ADR 0040). Writing and deleting only in folders a person lets Tuga write in, and only
   * when the person presses for each change (ADR 0041).
   */
  tuga: boolean;
}

/** A folder agents may reach: the most any agent gets. {@code source} names the source whose folder it is. */
export interface AgentStorageFolder {
  path: string;
  writable: boolean;
  source: string | null;
  usedBy: string[];
  /** Tuga may write in it (ADR 0041); only where agents may write, never a source's folder. */
  tuga: boolean;
}

export interface AgentStorageSettings {
  tools: AgentStorageTool[];
  folders: AgentStorageFolder[];
}

/** What an agent picked in its workspace's storage: tools, and the folders it reads and writes. */
export interface AgentStorageAccess {
  tools: StorageToolId[];
  read: string[];
  write: string[];
}

export const NO_STORAGE: AgentStorageAccess = { tools: [], read: [], write: [] };

/** A folder as a person types it: no leading or doubled slashes, ending in one. Empty when nothing is left. */
export function folderPath(typed: string): string {
  const parts = typed.trim().split('/').map((part) => part.trim()).filter((part) => part.length > 0);
  return parts.length === 0 ? '' : `${parts.join('/')}/`;
}

/** Whether the workspace lets agents reach this folder; to write, write in it (ADR 0037). Mirrors the API's check. */
export function storageReaches(settings: AgentStorageSettings, folder: string, write: boolean): boolean {
  if (!folder.endsWith('/') || folder.startsWith(RESERVED_FOLDER)) return false;
  return settings.folders.some((allowed) => folder.startsWith(allowed.path)
    && (!write || (allowed.writable && !settings.folders.some((each) => each.source && folder.startsWith(each.path)))));
}

/**
 * Whether the workspace still allows what the agent picked: every tool, and every folder. A tool needs a folder to use
 * it on. The API says the same as the problem "storage-unavailable".
 */
export function storagePicksAllowed(settings: AgentStorageSettings, access: AgentStorageAccess): boolean {
  const folders = [...access.read, ...access.write];
  if (access.tools.length === 0) return folders.length === 0;
  const allowed = new Set(settings.tools.filter((tool) => tool.allowed).map((tool) => tool.tool));
  return folders.length > 0 && access.tools.every((tool) => allowed.has(tool))
    && access.read.every((folder) => storageReaches(settings, folder, false))
    && access.write.every((folder) => storageReaches(settings, folder, true));
}

/** A folder as a person reads it: a source's folder by the source's name, else its path. */
export function storageFolderLabel(settings: AgentStorageSettings, path: string): string {
  const source = settings.folders.find((folder) => folder.source && path.startsWith(folder.path));
  if (!source?.source) return path;
  const rest = path.slice(source.path.length);
  return rest ? `${source.source} › ${rest}` : source.source;
}
