import { suggestedVariables, typedVariable, unknownVariables, variableNameProblem, withVariable } from './variables';

describe('variables', () => {
  it('takes names made for braces', () => {
    expect(variableNameProblem('  ')).toBe('empty');
    expect(variableNameProblem('company name')).toBe('invalid');
    expect(variableNameProblem('2fa')).toBe('invalid');
    expect(variableNameProblem(' company_name ')).toBeNull();
  });

  it('finds the names a text uses that the workspace does not have, ignoring case, once each', () => {
    const variables = [{ id: 'v1', name: 'company_name', value: 'Acme' }];
    expect(unknownVariables('For {{ Company_Name }}: {{topics}}, {{TOPICS}}, {{not a name}} and {single}.', variables))
      .toEqual(['topics']);
    expect(unknownVariables('Nothing to fill.', variables)).toEqual([]);
  });
});

describe('typing a variable', () => {
  const variables = [
    { id: '1', name: 'company', value: 'Acme' },
    { id: '2', name: 'product_area', value: 'Billing' },
    { id: '3', name: 'our_company_size', value: '40' },
  ];

  it('finds the {{ the caret is typing after, with what follows it', () => {
    expect(typedVariable('Write for {{co', 14)).toEqual({ start: 10, query: 'co' });
    expect(typedVariable('Write for {{', 12)).toEqual({ start: 10, query: '' });
    expect(typedVariable('Write for {{ pro', 16)).toEqual({ start: 10, query: 'pro' });
  });

  it('is nothing outside an open {{', () => {
    expect(typedVariable('Write for {{company}} now', 25)).toBeNull();
    expect(typedVariable('Write for { co', 14)).toBeNull();
    expect(typedVariable('{{a b', 5)).toBeNull();
    expect(typedVariable('', 0)).toBeNull();
  });

  it('lists names that start with the letters first, then names that hold them', () => {
    expect(suggestedVariables(variables, 'co').map((each) => each.name)).toEqual(['company', 'our_company_size']);
    expect(suggestedVariables(variables, '').map((each) => each.name)).toEqual(['company', 'our_company_size', 'product_area']);
    expect(suggestedVariables(variables, 'zzz')).toEqual([]);
  });

  it('puts {{name}} in place of what was typed, reusing closing braces already there', () => {
    expect(withVariable('Hi {{co', { start: 3, query: 'co' }, 7, 'company')).toEqual({ text: 'Hi {{company}}', caret: 14 });
    expect(withVariable('Hi {{co}} there', { start: 3, query: 'co' }, 7, 'company'))
      .toEqual({ text: 'Hi {{company}} there', caret: 14 });
    expect(withVariable('Hi {{ and more', { start: 3, query: '' }, 5, 'company'))
      .toEqual({ text: 'Hi {{company}} and more', caret: 14 });
  });
});
