/** A name and a value the workspace's agents and skills use by writing {{name}} in their instructions (ADR 0018). */
export interface Variable {
  id: string;
  name: string;
  value: string;
}

export const MAX_VARIABLE_NAME = 60;
export const MAX_VARIABLE_VALUE = 2000;
export const MAX_VARIABLES = 100;

const NAME = /^[A-Za-z][A-Za-z0-9_]*$/;
const USE = /\{\{\s*([A-Za-z][A-Za-z0-9_]*)\s*\}\}/g;

/** What is wrong with a name before the server is asked, or null. */
export function variableNameProblem(name: string): 'empty' | 'invalid' | null {
  const trimmed = name.trim();
  if (trimmed === '') return 'empty';
  return NAME.test(trimmed) ? null : 'invalid';
}

/** The {{name}}s a text uses that the workspace has no variable for, each once, as written. */
export function unknownVariables(text: string, variables: readonly Variable[]): string[] {
  const known = new Set(variables.map((variable) => variable.name.toLowerCase()));
  const unknown = new Map<string, string>();
  for (const match of text.matchAll(USE)) {
    const name = match[1];
    if (!known.has(name.toLowerCase()) && !unknown.has(name.toLowerCase())) unknown.set(name.toLowerCase(), name);
  }
  return [...unknown.values()];
}

export const byVariableName = (a: Variable, b: Variable) => a.name.localeCompare(b.name, undefined, { sensitivity: 'base' });

/** A {{name}} being typed: where its {{ starts and the letters after it, up to the caret. */
export interface TypedVariable {
  start: number;
  query: string;
}

const TYPING = /\{\{\s*([A-Za-z0-9_]*)$/;
/** How far back from the caret a {{ is looked for: a name is at most this long, plus its braces and spaces. */
const LOOK_BACK = MAX_VARIABLE_NAME + 8;

/** The {{name}} the caret is in the middle of typing, or null when it is not after an open {{. */
export function typedVariable(text: string, caret: number): TypedVariable | null {
  const before = text.slice(Math.max(0, caret - LOOK_BACK), caret);
  const found = TYPING.exec(before);
  if (!found) return null;
  return { start: caret - found[0].length, query: found[1] };
}

/** The workspace's variables for what is typed: names that start with it first, then names that hold it, A to Z. */
export function suggestedVariables(variables: readonly Variable[], query: string): Variable[] {
  const wanted = query.toLowerCase();
  const starts = variables.filter((variable) => variable.name.toLowerCase().startsWith(wanted));
  const holds = variables.filter((variable) => !variable.name.toLowerCase().startsWith(wanted)
    && variable.name.toLowerCase().includes(wanted));
  return [...starts.sort(byVariableName), ...holds.sort(byVariableName)];
}

/**
 * The text with the typed {{… replaced by {{name}}, and where the caret goes: after the closing braces. Braces already
 * closing it right after the caret are reused, not doubled.
 */
export function withVariable(text: string, typed: TypedVariable, caret: number, name: string): { text: string; caret: number } {
  const closing = /^[A-Za-z0-9_]*\s*\}\}/.exec(text.slice(caret));
  const end = closing ? caret + closing[0].length : caret;
  const used = `{{${name}}}`;
  return { text: text.slice(0, typed.start) + used + text.slice(end), caret: typed.start + used.length };
}
