import { describe, expect, it } from 'vitest';
import { first, last, match, page, step, TypeAhead } from './listbox';

const items = [
  { label: 'Alpha', disabled: true }, { label: 'Apple' }, { label: 'Avocado' }, { label: 'Banana' },
  ...Array.from({ length: 10 }, (_, n) => ({ label: `Cherry ${n}`, disabled: n === 4 })),
];

describe('listbox', () => {
  it('steps over disabled options and stays put at either end', () => {
    expect(first(items)).toBe(1);
    expect(step(items, 1, -1)).toBe(1);
    expect(last(items)).toBe(13);
    expect(step(items, 13, 1)).toBe(13);
  });

  it('pages about eight options, never onto a disabled one', () => {
    expect(page(items, 0, 1)).toBe(9);
    expect(page(items, 13, -1)).toBe(5);
    expect(page(items, 12, 1)).toBe(13);
    expect(page(items, 2, -1)).toBe(1);
  });

  it('finds the next option by its first letters, from the top when nothing is picked', () => {
    expect(match(items, -1, 'a')).toBe(1);
    expect(match(items, 1, 'a')).toBe(2);
    expect(match(items, 2, 'a')).toBe(1);
    expect(match(items, 1, 'av')).toBe(2);
    expect(match(items, 1, 'z')).toBe(-1);
  });

  it('joins letters typed close together into one word', () => {
    const typed = new TypeAhead();
    expect(typed.add('c', 1000)).toBe('c');
    expect(typed.add('h', 1500)).toBe('ch');
    expect(typed.typing(1600)).toBe(true);
    expect(typed.add('b', 2500)).toBe('b');
    expect(typed.typing(3500)).toBe(false);
  });
});
