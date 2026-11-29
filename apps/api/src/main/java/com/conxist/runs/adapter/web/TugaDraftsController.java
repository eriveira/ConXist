package com.conxist.runs.adapter.web;

import java.time.Instant;
import java.util.List;
import com.conxist.runs.application.DraftingSettingsRepository;
import com.conxist.runs.application.ModelStart;
import com.conxist.runs.application.TugaDrafts;
import com.conxist.runs.domain.AgentDraft;
import com.conxist.runs.domain.DraftKind;
import com.conxist.runs.domain.DraftPrompt;
import com.conxist.runs.domain.DraftingSettings;
import com.conxist.runs.domain.SkillDraft;
import com.conxist.runs.domain.SuggestedRules;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Tuga's drafting (ADR 0029): its settings in Settings › Tuga › Assisted creation, and a draft of an agent or a skill
 * from a name and a brief. A draft is only shown: the app creates it with the agents' own endpoints when the person
 * presses Create draft.
 */
@RestController
@RequestMapping("/api/tuga/drafting")
class TugaDraftsController {

    private final TugaDrafts drafts;

    TugaDraftsController(TugaDrafts drafts) {
        this.drafts = drafts;
    }

    @GetMapping
    DraftingView view() {
        return view(drafts.saved());
    }

    /**
     * Saves everything at once, if nothing changed since {@code revision} was read (409 otherwise); a {@code guide}
     * that is missing or empty restores ConXist's writing guide, missing {@code writingRules} put back ConXist's
     * suggested rules, and no {@code provider} drafts on Tuga's own model.
     */
    @PutMapping
    DraftingView change(@Valid @RequestBody DraftingRequest request) {
        return view(drafts.change(new DraftingSettings(request.enabled(), request.provider(), request.model(),
                request.effort(), request.draftAgents(), request.draftSkills(), request.writingRules(),
                request.guide(), null), request.revision()));
    }

    @PostMapping("/agent")
    AgentDraft draftAgent(@Valid @RequestBody BriefRequest request) {
        return drafts.draftAgent(request.name(), request.brief());
    }

    @PostMapping("/skill")
    SkillDraft draftSkill(@Valid @RequestBody BriefRequest request) {
        return drafts.draftSkill(request.name(), request.brief());
    }

    private DraftingView view(DraftingSettingsRepository.Saved saved) {
        DraftingSettings settings = saved.settings();
        ModelStart model = drafts.modelOf(settings);
        return new DraftingView(saved.revision(), settings.enabled(), drafts.ready(settings, DraftKind.AGENT),
                drafts.ready(settings, DraftKind.SKILL), new TugaController.Model(model.provider(), model.model(),
                        model.effort().name()), settings.modelPicked(), settings.draftAgents(), settings.draftSkills(),
                settings.writingRules(), settings.writingRulesEdited(), SuggestedRules.writing(),
                SuggestedRules.MORE_WRITING, settings.guideEdited() ? settings.guide() : DraftPrompt.DEFAULT_GUIDE,
                DraftPrompt.DEFAULT_GUIDE, settings.guideEdited(), settings.guideChangedAt(),
                DraftingSettings.MAX_WRITING_RULES, DraftingSettings.MAX_GUIDE, TugaDrafts.MAX_BRIEF);
    }

    /**
     * @param provider     the provider to draft on, or null to draft on Tuga's own model
     * @param writingRules the workspace's writing rules, empty for none, or null for ConXist's suggested rules
     * @param guide        the workspace's version of the writing guide, or null or empty for ConXist's
     */
    record DraftingRequest(@NotNull Long revision, @NotNull Boolean enabled, String provider, String model,
            String effort, @NotNull Boolean draftAgents, @NotNull Boolean draftSkills, String writingRules,
            String guide) {
    }

    /**
     * The name and brief as the person typed them; the brief is their words, so only its size is logged. The sizes
     * here only bound the request: the limits as people count characters are checked by {@link TugaDrafts}.
     */
    record BriefRequest(@NotNull @Size(max = TugaDrafts.MAX_NAME * 4) String name,
            @NotNull @Size(max = TugaDrafts.MAX_BRIEF * 4) String brief) {

        @Override
        public String toString() {
            return "BriefRequest[" + (brief == null ? 0 : brief.length()) + " characters]";
        }
    }

    /**
     * @param agentsReady  whether New agent can offer "Draft with Tuga" now
     * @param skillsReady  whether New skill can
     * @param model        what Tuga drafts on: the model picked for drafting, else Tuga's own
     * @param writingRules        the rules every draft follows: the workspace's, or ConXist's suggested ones
     * @param writingRulesEdited  whether the workspace saved its own writing rules
     * @param suggestedWritingRules ConXist's suggested writing rules, which Reset puts back
     * @param moreWritingRules    more writing rules a person may add, one press each
     * @param guide        the part a person can edit: the workspace's version, or ConXist's when it has none
     * @param conxistGuide ConXist's current writing guide, which Restore puts back
     * @param revision     what a change must send back, so a stale tab cannot undo a newer change
     */
    record DraftingView(long revision, boolean enabled, boolean agentsReady, boolean skillsReady,
            TugaController.Model model, boolean modelPicked, boolean draftAgents, boolean draftSkills,
            String writingRules, boolean writingRulesEdited, String suggestedWritingRules,
            List<String> moreWritingRules, String guide, String conxistGuide, boolean guideEdited, Instant guideChangedAt,
            int maxWritingRules, int maxGuide, int maxBrief) {
    }
}
