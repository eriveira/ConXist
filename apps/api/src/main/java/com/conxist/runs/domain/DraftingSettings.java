package com.conxist.runs.domain;

import java.time.Instant;
import com.conxist.platform.RuleViolation;

/**
 * How a workspace set up Tuga's drafting of agents and skills (ADR 0029), in Settings › Tuga › Assisted creation.
 *
 * @param enabled        whether Tuga drafts at all; off, New agent and New skill only start empty
 * @param provider       the provider Tuga drafts on, or {@code null} to draft on Tuga's own model
 * @param model          the model, set together with {@code provider}
 * @param effort         {@code LOW}, {@code MEDIUM} or {@code HIGH}, set together with {@code provider}
 * @param draftAgents    whether Tuga may draft agents
 * @param draftSkills    whether Tuga may draft skills
 * @param writingRules   the workspace's rules, added after the writing guide on every draft, may be empty;
 *                       {@code null} while it is on ConXist's suggested rules ({@link SuggestedRules#WRITING}), which the
 *                       accessor then returns (their text saved unchanged counts as {@code null})
 * @param guide          the workspace's version of ConXist's writing guide, or empty for ConXist's (ConXist's text saved
 *                       as it is counts as empty, so it keeps getting ConXist's updates)
 * @param guideChangedAt when the workspace last saved its own guide, or {@code null} when it uses ConXist's
 */
public record DraftingSettings(boolean enabled, String provider, String model, String effort, boolean draftAgents,
        boolean draftSkills, String writingRules, String guide, Instant guideChangedAt) {

    /** The most characters a workspace's writing rules may hold. */
    public static final int MAX_WRITING_RULES = 2_000;
    /** The most characters a workspace's version of the writing guide may hold. */
    public static final int MAX_GUIDE = 6_000;

    /**
     * What a workspace that never set up drafting uses: on, on Tuga's model, both kinds, ConXist's guide and ConXist's
     * suggested writing rules.
     */
    public static final DraftingSettings DEFAULT = new DraftingSettings(true, null, null, null, true, true, null, "",
            null);

    public DraftingSettings {
        if ((provider == null) != (model == null) || (provider == null) != (effort == null)) {
            throw new RuleViolation("drafting.model-incomplete", "Pick a provider, a model and an effort for drafting.");
        }
        if (effort != null && !effort.matches("LOW|MEDIUM|HIGH")) {
            throw new RuleViolation("model.unknown-effort", "Pick low, medium or high effort.");
        }
        writingRules = writingRules == null ? null : cleaned(writingRules);
        if (writingRules != null && SuggestedRules.same(writingRules, SuggestedRules.writing())) {
            writingRules = null;
        }
        guide = cleaned(guide);
        if (!guide.isEmpty() && DraftPrompt.isDefaultGuide(guide)) {
            guide = "";
        }
        // Counted in characters as people see them, as the app counts them, so an emoji is one.
        if (writingRules != null && writingRules.codePointCount(0, writingRules.length()) > MAX_WRITING_RULES) {
            throw new RuleViolation("drafting.rules-too-long",
                    "Your writing rules can be up to " + MAX_WRITING_RULES + " characters.");
        }
        if (guide.codePointCount(0, guide.length()) > MAX_GUIDE) {
            throw new RuleViolation("drafting.guide-too-long",
                    "The writing guide can be up to " + MAX_GUIDE + " characters.");
        }
        if (guide.isEmpty()) {
            guideChangedAt = null;
        }
    }

    /**
     * These settings saved over {@code before} at {@code at}: the guide's date moves only when its text differs, and goes
     * when the workspace is back on ConXist's guide.
     */
    public DraftingSettings savedOver(DraftingSettings before, Instant at) {
        Instant changedAt = guide.equals(before.guide) ? before.guideChangedAt : at;
        return new DraftingSettings(enabled, provider, model, effort, draftAgents, draftSkills, ownWritingRules(),
                guide, changedAt);
    }

    /** The rules Tuga follows after the writing guide: the workspace's own, or ConXist's suggested ones. */
    @Override
    public String writingRules() {
        return writingRules == null ? SuggestedRules.writing() : writingRules;
    }

    /** Whether the workspace saved writing rules of its own instead of ConXist's suggested ones. */
    public boolean writingRulesEdited() {
        return writingRules != null;
    }

    /** What the workspace saved as its writing rules: its own text, or {@code null} while on ConXist's suggestions. */
    public String ownWritingRules() {
        return writingRulesEdited() ? writingRules() : null;
    }

    /** Whether the workspace replaced ConXist's writing guide with its own version. */
    public boolean guideEdited() {
        return !guide.isEmpty();
    }

    /** Whether the workspace picked a model for drafting; if not, Tuga drafts on its own model. */
    public boolean modelPicked() {
        return provider != null;
    }

    /** Whether Tuga may draft this kind now. */
    public boolean allows(DraftKind kind) {
        return enabled && (kind == DraftKind.AGENT ? draftAgents : draftSkills);
    }

    /** A NUL can't be stored, and no rule needs one. */
    private static String cleaned(String text) {
        return text == null ? "" : text.replace("\r\n", "\n").replace("\0", "").strip();
    }
}
