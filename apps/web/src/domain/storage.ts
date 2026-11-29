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
