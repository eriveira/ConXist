package com.conxist.runs.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import com.conxist.agents.AgentBriefs;
import com.conxist.platform.Conflict;
import com.conxist.platform.CurrentWorkspace;
import com.conxist.platform.RuleViolation;
import com.conxist.platform.WorkspaceVariables;
import com.conxist.runs.domain.AgentDraft;
import com.conxist.runs.domain.DraftKind;
import com.conxist.runs.domain.DraftPrompt;
import com.conxist.runs.domain.DraftingSettings;
import com.conxist.runs.domain.SkillDraft;
import com.conxist.runs.domain.UnusableDraft;

/**
 * Tuga drafts an agent or a skill from a name and a short brief (ADR 0029), and Settings › Tuga › Assisted creation
 * sets how. A draft is one model call that must answer through {@link DraftPrompt#DRAFT_TOOL}, asked once more when the
 * answer can't be used, and checked in code. It reads no meeting, document or tool, creates nothing and keeps nothing:
 * the person reads the draft and creates it with the agents' own steps.
 */
public final class TugaDrafts {

    private static final System.Logger log = System.getLogger(TugaDrafts.class.getName());
    /** The most characters of a brief, as the New agent and New skill dialogs count them. */
    public static final int MAX_BRIEF = 1_000;
    /** The most characters of the name sent with a brief: the longer of an agent's (60) and a skill's (64). */
    public static final int MAX_NAME = 64;
    /** Two calls at most: the first, and one more when its answer can't be used. */
    private static final int MAX_CALLS = 2;

    private final DraftingSettingsRepository settings;
    private final Tuga tuga;
    private final LlmProviders providers;
    private final AgentBriefs agents;
    private final WorkspaceRunLimits limits;
    private final WorkspaceGuardrails guardrails;
    private final CurrentWorkspace workspace;
    private final WorkspaceVariables variables;
    private final Clock clock;

    public TugaDrafts(DraftingSettingsRepository settings, Tuga tuga, LlmProviders providers, AgentBriefs agents,
            WorkspaceRunLimits limits, WorkspaceGuardrails guardrails, CurrentWorkspace workspace,
            WorkspaceVariables variables, Clock clock) {
        this.settings = settings;
        this.tuga = tuga;
        this.providers = providers;
        this.agents = agents;
        this.limits = limits;
        this.guardrails = guardrails;
        this.workspace = workspace;
        this.variables = variables;
        this.clock = clock;
    }

    /** The workspace's settings with the revision a change must name; revision 0 when it never saved any. */
    public DraftingSettingsRepository.Saved saved() {
        return settings.find(workspace.id())
                .orElse(new DraftingSettingsRepository.Saved(DraftingSettings.DEFAULT, 0));
    }

    /** The model Tuga drafts on with these settings: the one picked for drafting, else Tuga's own. */
    public ModelStart modelOf(DraftingSettings current) {
        return current.modelPicked()
                ? new ModelStart(current.provider(), current.model(), ModelChoice.Effort.valueOf(current.effort()))
                : tuga.modelOf(tuga.saved().settings());
    }

    /** Whether Tuga can draft this kind now: drafting allows it, and its model is an allowed model of a connected one. */
    public boolean ready(DraftingSettings current, DraftKind kind) {
        ModelStart model = modelOf(current);
        return current.allows(kind) && model.provider() != null && providers.available(model.provider(), model.model());
    }

    /**
     * Saves what the workspace set, if nothing changed since {@code revision}. A picked model must be an allowed model
     * of a connected provider.
     */
    public DraftingSettingsRepository.Saved change(DraftingSettings changed, long revision) {
        Instant now = clock.instant();
        DraftingSettingsRepository.Saved current = saved();
        if (current.revision() != revision) {
            throw stale();
        }
        // A model that was allowed when picked may stay while other settings change; a new pick must be allowed now.
        if (changed.modelPicked() && !sameModel(changed, current.settings())
                && !providers.available(changed.provider(), changed.model())) {
            throw new RuleViolation("model.unavailable", "Pick an allowed model of a connected provider.");
        }
        DraftingSettings saved = changed.savedOver(current.settings(), now);
        if (!settings.save(workspace.id(), saved, revision, now)) {
            throw stale();
        }
        // Sizes only: the guide and rules are the workspace's own words.
        log.log(System.Logger.Level.INFO, "Workspace {0} changed drafting: {1}, model {2}, agents {3}, skills {4}, "
                + "rules {5} characters, guide {6}", workspace.id(), saved.enabled() ? "on" : "off",
                saved.modelPicked() ? saved.provider() + "/" + saved.model() + " " + saved.effort() : "Tuga's",
                saved.draftAgents(), saved.draftSkills(),
                saved.writingRulesEdited() ? saved.writingRules().length() : "ConXist's suggested",
                saved.guideEdited() ? "edited (" + saved.guide().length() + " characters)" : "as ConXist wrote it");
        return new DraftingSettingsRepository.Saved(saved, revision + 1);
    }

    /** Tuga drafts an agent: its purpose, instructions, the workspace's skills that fit, and skills it lacks. */
    public AgentDraft draftAgent(String name, String brief) {
        List<DraftPrompt.SkillOption> skills = agents.skillChoices().stream()
                .map(skill -> new DraftPrompt.SkillOption(skill.id(), skill.name(), skill.description(), skill.version()))
                .toList();
        AgentDraft draft = draft(DraftKind.AGENT, name, brief, skills, input -> AgentDraft.read(input, skills));
        // Missing skills are offered only where Tuga may draft them too.
        return saved().settings().allows(DraftKind.SKILL) ? draft : draft.withoutMissingSkills();
    }

    /** Tuga drafts a skill: when to use it, and its instructions. */
    public SkillDraft draftSkill(String name, String brief) {
        return draft(DraftKind.SKILL, name, brief, List.of(), SkillDraft::read);
    }

    private <T> T draft(DraftKind kind, String name, String brief, List<DraftPrompt.SkillOption> skills,
            Reader<T> reader) {
        // Pasted text can carry characters that don't show but the model reads; the person must see all of it.
        String trimmedName = DraftPrompt.plain(name);
        String trimmedBrief = DraftPrompt.plain(brief);
        check(trimmedName, trimmedBrief);
        DraftingSettings current = saved().settings();
        if (!current.allows(kind)) {
            throw new RuleViolation("drafting.off", kind == DraftKind.AGENT
                    ? "Tuga doesn't draft agents in this workspace. Turn it on in Settings, Tuga."
                    : "Tuga doesn't draft skills in this workspace. Turn it on in Settings, Tuga.");
        }
        if (!providers.anyConnected()) {
            throw new RuleViolation("drafting.no-model-key",
                    "No LLM provider is connected. Connect one in Settings, LLM providers.");
        }
        LlmProviders.Call call = providers.callFor(modelOf(current), "Tuga drafting " + kind.name().toLowerCase())
                .orElseThrow(() -> new RuleViolation("drafting.model-unavailable",
                        "The model Tuga drafts on can't be used now. Pick another in Settings, Tuga."));
        String system = DraftPrompt.system(kind, current, guardrails.current(), variables.of(workspace.id()), skills);
        String message = DraftPrompt.brief(kind, trimmedName, trimmedBrief);
        ModelPort.ToolSpec tool = kind == DraftKind.AGENT ? AGENT_TOOL : SKILL_TOOL;
        Duration limit = Duration.ofSeconds(limits.current().timeoutSeconds());
        Instant started = clock.instant();
        String problem = null;
        for (int calls = 1; calls <= MAX_CALLS; calls++) {
            // Both calls together stay within the workspace's Time limit.
            Duration timeout = limit.minus(Duration.between(started, clock.instant()));
            if (timeout.isNegative() || timeout.isZero()) {
                throw new RuleViolation("drafting.time-limit", "Tuga took too long to draft. Try again.");
            }
            Optional<Map<String, Object>> input = ask(call, system,
                    problem == null ? message : message + "\n\n" + DraftPrompt.again(problem), tool, timeout, kind);
            if (input.isEmpty()) {
                problem = "it did not call " + DraftPrompt.DRAFT_TOOL + ".";
                continue;
            }
            try {
                T draft = reader.read(input.get());
                // Never the brief or the draft: they are the workspace's words.
                log.log(System.Logger.Level.INFO, "Workspace {0}: Tuga drafted {1} on {2} in {3} call(s), {4} ms, "
                        + "prompt {5}", workspace.id(), kind.name().toLowerCase(), call.choice().id(), calls,
                        Duration.between(started, clock.instant()).toMillis(), DraftPrompt.version(current));
                return draft;
            } catch (UnusableDraft unusable) {
                problem = unusable.getMessage();
            }
        }
        log.log(System.Logger.Level.WARNING, "Workspace {0}: Tuga could not draft {1} on {2}: {3}", workspace.id(),
                kind.name().toLowerCase(), call.choice().id(), problem);
        throw new RuleViolation("drafting.no-draft", "Tuga couldn't write a usable draft. Try again, or say more in "
                + "the brief.");
    }

    private Optional<Map<String, Object>> ask(LlmProviders.Call call, String system, String message,
            ModelPort.ToolSpec tool, Duration timeout, DraftKind kind) {
        ModelPort.Turn turn;
        try {
            turn = call.port().next(call.key(), new ModelPort.Request(call.choice(), system, message, List.of(),
                    List.of(tool), timeout));
        } catch (ModelPort.Timeout late) {
            throw new RuleViolation("drafting.time-limit", "Tuga took too long to draft. Try again.");
        } catch (ModelPort.Failure failure) {
            // The reason and the cause's class only: an SDK message can quote the model's answer.
            log.log(System.Logger.Level.WARNING, "Workspace {0}: drafting {1} failed, {2} ({3})", workspace.id(),
                    kind.name().toLowerCase(), failure.reason(),
                    failure.getCause() == null ? "no cause" : failure.getCause().getClass().getName());
            throw new RuleViolation("run.model-" + failure.reason().name().toLowerCase().replace('_', '-'),
                    failure.getMessage());
        }
        if (turn.stop() == ModelPort.Stop.REFUSED) {
            throw new RuleViolation("drafting.declined", "The model declined to write this draft. Change the brief "
                    + "and try again.");
        }
        return turn.toolCalls().stream().filter(c -> DraftPrompt.DRAFT_TOOL.equals(c.name())).findFirst()
                .map(ModelPort.ToolCall::input);
    }

    private static void check(String name, String brief) {
        if (name.isEmpty()) {
            throw new RuleViolation("drafting.name-required", "Give it a name first.");
        }
        if (name.codePointCount(0, name.length()) > MAX_NAME) {
            throw new RuleViolation("drafting.name-too-long", "Keep the name to " + MAX_NAME + " characters.");
        }
        if (brief.isEmpty()) {
            throw new RuleViolation("drafting.brief-required", "Say in a sentence or two what it should do.");
        }
        if (brief.codePointCount(0, brief.length()) > MAX_BRIEF) {
            throw new RuleViolation("drafting.brief-too-long", "Keep the brief to " + MAX_BRIEF + " characters.");
        }
    }

    private static boolean sameModel(DraftingSettings a, DraftingSettings b) {
        return a.modelPicked() && a.provider().equals(b.provider()) && a.model().equals(b.model());
    }

    /** A save made from values another tab has since changed would quietly undo that change; it is refused. */
    private static Conflict stale() {
        return new Conflict("drafting.changed", "These settings changed in another tab or window. Reload to see them, "
                + "then save again.");
    }

    @FunctionalInterface
    private interface Reader<T> {
        T read(Map<String, Object> input);
    }

    private static final Map<String, Object> TEXT = Map.of("type", "string");

    /** The agent's draft, in a schema every provider's strict mode takes: every field required, nothing else. */
    static final ModelPort.ToolSpec AGENT_TOOL = new ModelPort.ToolSpec(DraftPrompt.DRAFT_TOOL,
            "Give the agent's draft. Call it once, with the whole draft.", Map.of(
                    "type", "object",
                    "properties", Map.of(
                            "purpose", TEXT,
                            "instructions", TEXT,
                            "skills", Map.of("type", "array", "items", object(Map.of("id", TEXT, "why", TEXT))),
                            "missing_skills", Map.of("type", "array",
                                    "items", object(Map.of("name", TEXT, "brief", TEXT)))),
                    "required", List.of("purpose", "instructions", "skills", "missing_skills"),
                    "additionalProperties", false));

    /** The skill's draft. */
    static final ModelPort.ToolSpec SKILL_TOOL = new ModelPort.ToolSpec(DraftPrompt.DRAFT_TOOL,
            "Give the skill's draft. Call it once, with the whole draft.",
            object(Map.of("description", TEXT, "instructions", TEXT)));

    private static Map<String, Object> object(Map<String, Object> properties) {
        return Map.of("type", "object", "properties", properties, "required", List.copyOf(properties.keySet()),
                "additionalProperties", false);
    }
}
