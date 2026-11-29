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
  accessKeyId: string;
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
    case 'storage.secret': case 'storage.r2-denied': return 'secret';
    default: return null;
  }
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
