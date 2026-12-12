/**
 * Folders of the computer ConXist runs on, for "Choose where to save" (ADR 0067). Paths are absolute and end in "/";
 * `shown` writes the home folder as "~".
 */
export interface ComputerPlace {
  label: string;
  path: string;
}

export interface ComputerEntry {
  name: string;
  path: string;
}

export interface ComputerFolder {
  path: string;
  shown: string;
  /** The folder above, while it is still one the computer allows; null at the top. */
  parent: string | null;
  places: ComputerPlace[];
  folders: ComputerEntry[];
  files: string[];
  /** More than the window lists. */
  cut: boolean;
}

/** The computer's home folder as `shown` gives it, learnt from the first allowed folder when it is home. */
export interface ComputerHome {
  /** The first allowed folder's real path. */
  top: string;
  /** Its shown path, "~/" when it is the home folder. */
  topShown: string;
  places: ComputerPlace[];
}

export function homeOf(folder: ComputerFolder): ComputerHome {
  return { top: folder.path, topShown: folder.shown, places: folder.places };
}

/** A folder of this computer with "~" for the home folder, when the home folder is known. */
export function shownPath(path: string, home: ComputerHome | null): string {
  if (home && home.topShown === '~/' && path.startsWith(home.top)) return `~/${path.slice(home.top.length)}`;
  return path;
}

/** A folder's last name: "Meeting notes" for "/Users/a/Meeting notes/". */
export function lastName(path: string): string {
  const parts = path.split('/').filter(Boolean);
  return parts.at(-1) ?? path;
}

/** Why a new folder's name can't be used, as the API checks it (`ComputerPath.name`), or null. */
export function newFolderProblem(name: string): 'invalid' | null {
  const clean = name.trim();
  if (!clean) return null;
  // eslint-disable-next-line no-control-regex
  return clean.length > 255 || clean.startsWith('.') || /[/\\:\u0000-\u001f\u007f-\u009f]/.test(clean) ? 'invalid' : null;
}
