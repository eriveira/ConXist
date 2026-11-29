import type { AgentDefinition } from './agents';
import { type AgentDraft, type DraftingSettings, draftedAgent, draftedSkill, unchangedDrafting } from './drafting';

const SETTINGS: DraftingSettings = {
  revision: 2, enabled: true, agentsReady: true, skillsReady: true,
  model: { provider: 'anthropic', model: 'claude-opus-5-5', effort: 'HIGH' }, modelPicked: false,
  draftAgents: true, draftSkills: false, writingRules: 'Be brief.', writingRulesEdited: true,
  suggestedWritingRules: 'One job each.', moreWritingRules: [], guide: 'ConXist guide', conxistGuide: 'ConXist guide',
  guideEdited: false, guideChangedAt: null, maxWritingRules: 2000, maxGuide: 6000, maxBrief: 1000,
};

describe('unchangedDrafting', () => {
  it('keeps drafting on Tuga’s model and on ConXist’s guide while the workspace has picked neither', () => {
    expect(unchangedDrafting(SETTINGS)).toEqual({
      revision: 2, enabled: true, provider: null, model: null, effort: null, draftAgents: true, draftSkills: false,
      writingRules: 'Be brief.', guide: null,
    });
  });

  it('keeps the picked model and the workspace’s own guide', () => {
    const change = unchangedDrafting({ ...SETTINGS, modelPicked: true, guideEdited: true, guide: 'Ours' });
    expect(change).toMatchObject({ provider: 'anthropic', model: 'claude-opus-5-5', effort: 'HIGH', guide: 'Ours' });
  });

  it('keeps the workspace on ConXist’s suggested writing rules while it saved none of its own', () => {
    expect(unchangedDrafting({ ...SETTINGS, writingRulesEdited: false }).writingRules).toBeNull();
  });
});

describe('draftedAgent', () => {
  const created: AgentDefinition = {
    name: 'Bug drafter', purpose: '', instructions: '', skills: [], tools: ['GET_TRANSCRIPT'], mcpTools: [],
    model: { provider: 'anthropic', model: 'claude-sonnet-5-5', effort: 'MEDIUM' },
  };
  const draft: AgentDraft = {
    purpose: 'Turns bugs into reports.', instructions: '1. Find bugs.',
    skills: [{ id: 's1', name: 'Bug triage', version: 3, why: 'Spots bugs.' }, { id: 's2', name: 'Style', version: 1, why: '' }],
    missingSkills: [],
  };

  it('takes the purpose, instructions and only the ticked skills, and keeps the rest as created', () => {
    expect(draftedAgent(created, draft, new Set(['s1']))).toEqual({
      ...created, purpose: 'Turns bugs into reports.', instructions: '1. Find bugs.', skills: [{ skillId: 's1', version: 3 }],
    });
  });
});

describe('draftedSkill', () => {
  it('takes the description and instructions, and keeps the name and needs', () => {
    expect(draftedSkill({ name: 'Find duplicates', description: '', instructions: '', needs: ['X'] },
      { description: 'Use before filing.', instructions: '1. Search.' }))
      .toEqual({ name: 'Find duplicates', description: 'Use before filing.', instructions: '1. Search.', needs: ['X'] });
  });
});
