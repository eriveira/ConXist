package com.conxist.flows.application;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import com.conxist.agents.AgentCards;
import com.conxist.agents.AgentCards.AgentCard;
import com.conxist.flows.domain.Box;
import com.conxist.flows.domain.BoxKind;
import com.conxist.flows.domain.Flow;
import com.conxist.flows.domain.FlowProblem;
import com.conxist.platform.Conflict;
import com.conxist.platform.CurrentWorkspace;
import com.conxist.platform.NotFound;
import com.conxist.platform.UnitOfWork;

/** What every flow use case shares: finding a flow of the current workspace, saving it safely, and its view. */
public final class FlowBook {

    private final FlowRepository flows;
    private final CurrentWorkspace workspace;
    private final AgentCards agents;
    private final UnitOfWork unitOfWork;
    private final Clock clock;

    public FlowBook(FlowRepository flows, CurrentWorkspace workspace, AgentCards agents, UnitOfWork unitOfWork,
            Clock clock) {
        this.flows = flows;
        this.workspace = workspace;
        this.agents = agents;
        this.unitOfWork = unitOfWork;
        this.clock = clock;
    }

    FlowRepository flows() {
        return flows;
    }

    UUID workspaceId() {
        return workspace.id();
    }

    Clock clock() {
        return clock;
    }

    <T> T inTransaction(Supplier<T> work) {
        return unitOfWork.inTransaction(work);
    }

    Flow load(UUID flowId) {
        return flows.find(workspace.id(), flowId)
                .orElseThrow(() -> new NotFound("flow.not-found", "This flow no longer exists."));
    }

    /** Loads the flow as the person last saw it; refuses when it has changed since, for example in another tab. */
    Flow load(UUID flowId, long expectedRevision) {
        Flow flow = load(flowId);
        if (flow.revision() != expectedRevision) {
            throw changed();
        }
        return flow;
    }

    /** Saves a changed flow, keeping names unique in the workspace. Saving an unchanged flow does nothing. */
    void save(Flow before, Flow after) {
        if (after == before) {
            return;
        }
        if (flows.nameTaken(after.workspaceId(), after.name(), after.id())) {
            throw nameTaken(after.name());
        }
        if (!flows.update(after, before.revision())) {
            throw changed();
        }
    }

    FlowView view(Flow flow) {
        return new FlowView(flow.id(), flow.name(), flow.description(), flow.draft(), flow.revision(),
                problems(flow, cards()), flow.createdAt(), flow.updatedAt());
    }

    Map<UUID, AgentCard> cards() {
        return agents.all().stream().collect(Collectors.toMap(AgentCard::id, Function.identity(), (a, b) -> a));
    }

    /**
     * The drawing's own problems, then each agent box whose agent is gone, archived, or not published at the version
     * it stays on.
     */
    static List<FlowProblem> problems(Flow flow, Map<UUID, AgentCard> cards) {
        List<FlowProblem> problems = new ArrayList<>(flow.draft().problems());
        for (Box box : flow.draft().boxes()) {
            if (box.kind() == BoxKind.AGENT && box.agent().agentId() != null) {
                AgentCard card = cards.get(box.agent().agentId());
                if (card == null || card.archived() || box.agent().version() > card.publishedVersion()) {
                    problems.add(new FlowProblem(FlowProblem.AGENT_UNAVAILABLE, box.id()));
                }
            }
        }
        return List.copyOf(problems);
    }

    static Conflict changed() {
        return new Conflict("flow.changed", "This flow was changed in another tab. Reload to see the latest.");
    }

    static Conflict nameTaken(String name) {
        return new Conflict("flow.name-taken", "Another flow is already called \"" + name + "\". Pick another name.");
    }
}
