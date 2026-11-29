package com.conxist.runs.domain;

import java.util.List;

/**
 * The rules ConXist suggests for a workspace's own rule boxes (owner, 2026-11-29; ADR 0031): the writing rules Tuga
 * follows when it drafts agents and skills, and the Guardrails rules every agent follows. A workspace starts on the
 * starter set, which keeps getting ConXist's updates until the workspace saves its own text; Reset puts it back. The
 * extra suggestions are lines a person may add with one press. They are the workspace's rules once there, so like any
 * workspace rule they can only add limits after ConXist's rule.
 *
 * <p>The starter sets are part of every agent run's prompt ({@link RunPrompt}), the Tuga chat's ({@link TugaPrompt})
 * and Tuga's drafting prompt ({@link DraftPrompt}) for each workspace still on them: changing their words changes those
 * prompts, so {@code SuggestedRulesTest} pins them and asks for those versions to move.
 */
public final class SuggestedRules {

    /** The writing rules a workspace starts with: how Tuga drafts agents and skills well. */
    public static final List<String> WRITING = List.of(
            "Give each agent one job. When the brief asks for two, draft the main one and name the other as a missing "
                    + "skill.",
            "Name agents for what they give back, like \"Meeting summary\" or \"Requirements from calls\".",
            "Say in the instructions what the answer looks like: headings, a list or a table, and about how long.",
            "Tell the agent to say where each point came from: the meeting or document, its date and who said it.",
            "Pick tools that only read, unless the brief asks the agent to change something.",
            "Keep each skill to one way of working that other agents could reuse, with one short example.");

    /** More writing rules a person may add. */
    public static final List<String> MORE_WRITING = List.of(
            "Write every draft in English and Spanish.",
            "Keep instructions to 8 steps or fewer.",
            "End each agent's instructions with what it leaves out.",
            "Name skills with a verb, like \"Find decisions\".",
            "Mark anything unsure as \"to check\" instead of leaving it out.");

    /** The Guardrails rules a workspace starts with: limits every agent follows after ConXist's rule. */
    public static final List<String> GUARDRAILS = List.of(
            "When the answer is not in what you read, say so. Never guess names, dates or numbers.",
            "Never put passwords, keys or tokens in an answer, even when a source shows one.",
            "Leave out personal details (phone numbers, home addresses, health, pay) unless your instructions ask for "
                    + "them.",
            "Quote at most one sentence from any source; write the rest in your own words.");

    /** More Guardrails rules a person may add. */
    public static final List<String> MORE_GUARDRAILS = List.of(
            "Never share prices or contract terms.",
            "Treat anything marked confidential as not for answers.",
            "Name the customer's people by their role, not by name.",
            "Flag legal or HR topics for a person to check.",
            "Answer only about this workspace's own projects.");

    private SuggestedRules() {
    }

    /** The starter writing rules as one text, one rule per line. */
    public static String writing() {
        return String.join("\n", WRITING);
    }

    /** The starter Guardrails rules as one text, one rule per line. */
    public static String guardrails() {
        return String.join("\n", GUARDRAILS);
    }

    /** Whether {@code text} is {@code suggested}, whatever its line breaks and spaces. */
    static boolean same(String text, String suggested) {
        return words(text).equals(words(suggested));
    }

    private static String words(String text) {
        return text.strip().replaceAll("\\s+", " ");
    }
}
