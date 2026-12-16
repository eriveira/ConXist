import { describe, expect, it } from 'vitest';
import {
  changed, citationsOf, indexing, type KnowledgeChange, type KnowledgeStatus, MAX_RECENT, rangeOf, recentQuestions,
  rememberQuestion, reindexes, settingsValid,
} from './knowledge';

const SAVED: KnowledgeChange = {
  model: 'text-embedding-3-small', passageTokens: 400, overlapTurns: 1, results: 10, lowestMatch: 0.3, titleInFront: true,
  revision: 2,
};
const LIMITS = { minPassageTokens: 200, maxPassageTokens: 1000, maxOverlapTurns: 3, minResults: 1, maxResults: 20, maxQuestion: 1000 };

describe('knowledge', () => {
  it('turns only the numbers of passages it was given into citations', () => {
    expect(citationsOf('Launch is March 3 [1][2]. See [7] and [0].', 2)).toEqual([
      { text: 'Launch is March 3 ' }, { cite: 1 }, { cite: 2 }, { text: '. See [7] and [0].' },
    ]);
    expect(citationsOf('[2]', 2)).toEqual([{ cite: 2 }]);
  });

  it('says which changes re-index and which only change searches', () => {
    expect(reindexes(SAVED, { ...SAVED, results: 5, lowestMatch: 0.5 })).toBe(false);
    expect(changed(SAVED, { ...SAVED, results: 5 })).toBe(true);
    expect(reindexes(SAVED, { ...SAVED, passageTokens: 600 })).toBe(true);
    expect(reindexes(SAVED, { ...SAVED, titleInFront: false })).toBe(true);
    expect(changed(SAVED, { ...SAVED })).toBe(false);
  });

  it('checks each value against the limits', () => {
    expect(settingsValid(SAVED, LIMITS)).toBe(true);
    expect(settingsValid({ ...SAVED, passageTokens: 150 }, LIMITS)).toBe(false);
    expect(settingsValid({ ...SAVED, results: 2.5 }, LIMITS)).toBe(false);
    expect(settingsValid({ ...SAVED, lowestMatch: Number.NaN }, LIMITS)).toBe(false);
  });

  it('speaks up only while meetings wait or a pass stopped', () => {
    const status: KnowledgeStatus = {
      ready: true, model: 'text-embedding-3-small', meetings: 3, indexed: 3, waiting: 0, failed: [], stopped: null, sources: [],
    };
    expect(indexing(status)).toBe(false);
    expect(indexing({ ...status, waiting: 1, indexed: 2 })).toBe(true);
    expect(indexing({ ...status, stopped: 'Key refused' })).toBe(true);
    expect(indexing({ ...status, ready: false, waiting: 3 })).toBe(false);
  });

  it('names a passage’s place by its times', () => {
    const passage = { sourceId: 's', meetingId: 'm', title: 'T', recordedAt: null, text: '', score: 1 };
    expect(rangeOf({ ...passage, from: '00:01:00', to: '00:03:10' })).toBe('00:01:00–00:03:10');
    expect(rangeOf({ ...passage, from: '00:01:00', to: '00:01:00' })).toBe('00:01:00');
    expect(rangeOf({ ...passage, from: '', to: '' })).toBe('');
  });

  it('keeps the newest questions first, each once, per workspace', () => {
    window.localStorage.clear();
    for (let i = 0; i < MAX_RECENT + 2; i++) rememberQuestion('w1', `Question ${i}`);
    rememberQuestion('w1', ' Question 3 ');
    expect(recentQuestions('w1')).toEqual(['Question 3', 'Question 6', 'Question 5', 'Question 4', 'Question 2']);
    expect(recentQuestions('w2')).toEqual([]);
  });
});
