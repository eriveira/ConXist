/**
 * A workspace's rule boxes (Guardrails rules and Tuga's writing rules, ADR 0031) start with ConXist's suggestions and
 * offer more rules to add with one press. These keep that to plain text: one rule per line.
 */

/** The same text, whatever its spaces and line breaks, as the API compares it. */
function words(text: string): string {
  return text.trim().replace(/\s+/g, ' ');
}

/** Whether a rule is already one of the lines of `text`. */
export function hasRule(text: string, rule: string): boolean {
  const wanted = words(rule);
  return text.split('\n').some((line) => words(line) === wanted);
}

/** `text` with `rule` added as its last line, unless it is there already. */
export function withRule(text: string, rule: string): string {
  if (hasRule(text, rule)) return text;
  const kept = text.replace(/\s+$/, '');
  return kept === '' ? rule : `${kept}\n${rule}`;
}

/** Whether `text` is the suggested rules, so saving it keeps the workspace on ConXist's suggestions. */
export function isSuggested(text: string, suggested: string): boolean {
  return words(text) === words(suggested);
}
