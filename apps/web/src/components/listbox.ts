/**
 * How a pick-one list moves, kept apart from how it draws so it can be tested alone (ADR 0052). An index is a place in
 * the list; a disabled option can never be the active one.
 */
export interface ListItem { label: string; disabled?: boolean }

/** How far Page Up and Page Down move. */
export const PAGE = 8;
/** Letters typed within this many milliseconds of each other search as one word. */
export const TYPING_PAUSE_MS = 700;

export function usable(items: readonly ListItem[], index: number): boolean {
  return index >= 0 && index < items.length && !items[index].disabled;
}

/** The next usable option from {@code from} (not counted), {@code by} steps at a time; {@code from} when none is left. */
export function step(items: readonly ListItem[], from: number, by: 1 | -1): number {
  for (let index = from + by; index >= 0 && index < items.length; index += by) if (usable(items, index)) return index;
  return from;
}

export const first = (items: readonly ListItem[]) => step(items, -1, 1);
export const last = (items: readonly ListItem[]) => step(items, items.length, -1);

/** About a page down or up, landing on a usable option: the nearest one past the page, else the nearest before it. */
export function page(items: readonly ListItem[], from: number, by: 1 | -1): number {
  const target = Math.min(items.length - 1, Math.max(0, from + by * PAGE));
  if (usable(items, target)) return target;
  const further = step(items, target, by);
  return further !== target ? further : step(items, target, by === 1 ? -1 : 1);
}

/**
 * The first usable option whose label starts with {@code text}, searching on from {@code from}. A single letter starts
 * after {@code from}, so pressing it again moves to the next option with that letter; with no option yet it starts at
 * the top. Returns -1 when none matches.
 */
export function match(items: readonly ListItem[], from: number, text: string): number {
  const start = from < 0 ? 0 : from + (text.length === 1 ? 1 : 0);
  const wanted = text.toLowerCase();
  for (let n = 0; n < items.length; n++) {
    const index = (start + n) % items.length;
    if (usable(items, index) && items[index].label.toLowerCase().startsWith(wanted)) return index;
  }
  return -1;
}

/** The letters typed so far: a pause longer than {@link TYPING_PAUSE_MS} starts a new word. */
export class TypeAhead {
  private text = '';
  private at = 0;

  add(key: string, now = Date.now()): string {
    this.text = (now - this.at < TYPING_PAUSE_MS ? this.text : '') + key;
    this.at = now;
    return this.text;
  }

  /** True while a word is being typed, when Space is part of it rather than a pick. */
  typing(now = Date.now()): boolean {
    return this.text !== '' && now - this.at < TYPING_PAUSE_MS;
  }

  reset() {
    this.text = '';
    this.at = 0;
  }
}
