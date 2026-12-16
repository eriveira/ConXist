package com.conxist.knowledge.domain;

import java.util.List;
import com.conxist.platform.RuleViolation;

/**
 * What a workspace set in Settings, Knowledge (ADR 0070): the embedding model, how meetings are cut into passages, and
 * how many passages a search gives back. A change to the model or the cut makes the index again; a change to the
 * search does not.
 *
 * @param passageTokens about how many tokens one passage holds
 * @param overlapTurns  how many speaker turns of the end of one passage start the next
 * @param results       how many passages one search gives back
 * @param lowestMatch   how close, from 0 to 1, a passage must be to come back
 * @param titleInFront  whether each passage is embedded with the meeting's title and date in front
 */
public record KnowledgeSettings(String model, int passageTokens, int overlapTurns, int results, double lowestMatch,
        boolean titleInFront) {

    public static final int MIN_PASSAGE_TOKENS = 200;
    public static final int MAX_PASSAGE_TOKENS = 1_000;
    public static final int MAX_OVERLAP_TURNS = 3;
    public static final int MIN_RESULTS = 1;
    public static final int MAX_RESULTS = 20;

    /** Where a workspace starts: the first model, about 400 tokens, one turn of overlap, ten results. */
    public static KnowledgeSettings defaults(List<String> models) {
        return new KnowledgeSettings(models.getFirst(), 400, 1, 10, 0.3, true);
    }

    /** These settings, refused when a value is outside what Settings offers. */
    public KnowledgeSettings checked(List<String> models) {
        if (model == null || !models.contains(model)) {
            throw new RuleViolation("knowledge.model-unknown", "Pick one of the embedding models listed.");
        }
        if (passageTokens < MIN_PASSAGE_TOKENS || passageTokens > MAX_PASSAGE_TOKENS) {
            throw new RuleViolation("knowledge.passage-size", "A passage can be " + MIN_PASSAGE_TOKENS + " to "
                    + MAX_PASSAGE_TOKENS + " tokens.");
        }
        if (overlapTurns < 0 || overlapTurns > MAX_OVERLAP_TURNS) {
            throw new RuleViolation("knowledge.overlap", "The overlap can be 0 to " + MAX_OVERLAP_TURNS + " turns.");
        }
        if (results < MIN_RESULTS || results > MAX_RESULTS) {
            throw new RuleViolation("knowledge.results", "A search can give back " + MIN_RESULTS + " to "
                    + MAX_RESULTS + " passages.");
        }
        if (Double.isNaN(lowestMatch) || lowestMatch < 0 || lowestMatch > 1) {
            throw new RuleViolation("knowledge.lowest-match", "The lowest match is a number from 0 to 1.");
        }
        return this;
    }

    /**
     * What the index is made with: passages made with another recipe are made again. The search settings are not in
     * it, since they change nothing kept.
     */
    public String recipe() {
        return model + "|" + passageTokens + "|" + overlapTurns + "|" + (titleInFront ? "title" : "plain");
    }
}
