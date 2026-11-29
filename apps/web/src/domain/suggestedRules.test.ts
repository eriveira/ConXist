import { describe, expect, it } from 'vitest';
import { hasRule, isSuggested, withRule } from './suggestedRules';

describe('suggested rules', () => {
  it('adds a rule as a new last line', () => {
    expect(withRule('One.\nTwo.\n\n', 'Three.')).toBe('One.\nTwo.\nThree.');
  });

  it('starts an empty box with the rule alone', () => {
    expect(withRule('  ', 'Three.')).toBe('Three.');
  });

  it('does not add a rule twice, whatever its spaces', () => {
    expect(withRule('One.\n  Three. ', 'Three.')).toBe('One.\n  Three. ');
    expect(hasRule('One.\nThree.', 'Three.')).toBe(true);
    expect(hasRule('One. Three.', 'Three.')).toBe(false);
  });

  it('tells the suggestions apart from an edited text', () => {
    expect(isSuggested('One.\n Two.\n', 'One.\nTwo.')).toBe(true);
    expect(isSuggested('One.', 'One.\nTwo.')).toBe(false);
  });
});
