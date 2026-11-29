/** Plaud's view in Sources (ADR 0029): a person's meetings, read live from a Plaud MCP server. */

export interface PlaudMeeting {
  id: string;
  /** As Plaud gives it: shown as text only. */
  title: string;
  /** When it was recorded, or null when Plaud gives no date. */
  recordedAt: string | null;
  durationMillis: number | null;
}

export interface PlaudMeetingsPage {
  meetings: PlaudMeeting[];
  /** Whether an older page may follow. */
  more: boolean;
}

export interface PlaudNote {
  title: string;
  text: string;
}

export interface PlaudLine {
  speaker: string;
  startMillis: number;
  text: string;
}

export interface PlaudTranscript {
  /** False while Plaud is still transcribing. */
  ready: boolean;
  lines: PlaudLine[];
  /** The cursor for the next page, or null at the end. */
  next: string | null;
}

export type DayGroup = 'today' | 'yesterday' | 'date' | 'undated';

/** Meetings in the order Plaud gives them (newest first), cut into days in the person's time zone. */
export function byDay(meetings: readonly PlaudMeeting[], now: Date): { key: string; group: DayGroup; date: Date | null; meetings: PlaudMeeting[] }[] {
  const days: { key: string; group: DayGroup; date: Date | null; meetings: PlaudMeeting[] }[] = [];
  const today = startOfDay(now);
  for (const meeting of meetings) {
    const date = meeting.recordedAt ? new Date(meeting.recordedAt) : null;
    const valid = date !== null && !Number.isNaN(date.getTime());
    const day = valid ? startOfDay(date) : null;
    const key = day ? day.toISOString() : 'undated';
    let group: DayGroup = 'undated';
    if (day) {
      const back = Math.round((today.getTime() - day.getTime()) / 86_400_000);
      group = back === 0 ? 'today' : back === 1 ? 'yesterday' : 'date';
    }
    const last = days[days.length - 1];
    if (last && last.key === key) last.meetings.push(meeting);
    else days.push({ key, group, date: day, meetings: [meeting] });
  }
  return days;
}

/** A start time in a transcript, as 0:05 or 1:02:03. */
export function timestamp(millis: number): string {
  const total = Math.max(0, Math.floor(millis / 1000));
  const hours = Math.floor(total / 3600);
  const minutes = Math.floor((total % 3600) / 60);
  const seconds = String(total % 60).padStart(2, '0');
  return hours > 0 ? `${hours}:${String(minutes).padStart(2, '0')}:${seconds}` : `${minutes}:${seconds}`;
}

/** Minutes, rounded up, at least 1; null when unknown. */
export function minutes(durationMillis: number | null): number | null {
  return durationMillis === null || durationMillis <= 0 ? null : Math.max(1, Math.ceil(durationMillis / 60_000));
}

function startOfDay(date: Date): Date {
  return new Date(date.getFullYear(), date.getMonth(), date.getDate());
}
