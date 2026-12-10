/**
 * The largest file a person may send, checked before it goes. The server applies the same limit and has the
 * final word (conxist.capture in apps/api application.yml).
 */
export const MAX_FILE_BYTES = 25 * 1024 * 1024;
