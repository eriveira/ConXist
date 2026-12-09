package com.conxist.flows.application;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import com.conxist.agents.AgentCards;
import com.conxist.agents.AgentCards.AgentCard;
import com.conxist.connectors.PlaudAccess;
import com.conxist.connectors.StoredFileLabels;
import com.conxist.flows.domain.Box;
import com.conxist.flows.domain.BoxKind;
import com.conxist.flows.domain.Flow;
import com.conxist.flows.domain.FlowProblem;
import com.conxist.flows.domain.FlowVersion;
import com.conxist.flows.domain.SourceSettings;
import com.conxist.platform.Conflict;
import com.conxist.platform.CurrentWorkspace;
import com.conxist.platform.NotFound;
import com.conxist.platform.UnitOfWork;
import com.conxist.sources.Provider;
import com.conxist.sources.SourceCatalog;
import com.conxist.sources.SourceSummary;

/** What every flow use case shares: finding a flow of the current workspace, saving it safely, and its view. */
public final class FlowBook {

    private final FlowRepository flows;
    private final FlowVersionRepository versions;
    private final CurrentWorkspace workspace;
    private final AgentCards agents;
    private final SourceCatalog sources;
    private final PlaudAccess connections;
    private final StoredFileLabels folders;
    private final UnitOfWork unitOfWork;
    private final Clock clock;

    public FlowBook(FlowRepository flows, FlowVersionRepository versions, CurrentWorkspace workspace, AgentCards agents, SourceCatalog sources,
            PlaudAccess connections, StoredFileLabels folders, UnitOfWork unitOfWork, Clock clock) {
        this.flows = flows;
        this.versions = versions;
        this.workspace = workspace;
        this.agents = agents;
        this.sources = sources;
        this.connections = connections;
        this.folders = folders;
        this.unitOfWork = unitOfWork;
        this.clock = clock;
    }

    FlowRepository flows() {
        return flows;
    }

    FlowVersionRepository versions() {
        return versions;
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
        FlowVersion live = versions.live(flow.workspaceId(), flow.id()).orElse(null);
        return new FlowView(flow.id(), flow.name(), flow.description(), flow.draft(), flow.revision(),
                problems(flow, uses(List.of(flow))), live == null ? 0 : live.number(), live == null ? null : live.graph(),
                live == null || !live.graph().sameWork(flow.draft()), flow.createdAt(), flow.updatedAt());
    }

    /**
     * What these flows of the workspace may use now (ADR 0045): its agents, the sources a flow can read (not upload
     * sources, which are read as their folders), the connections that play Source, and which of the folders the flows
     * read agents can read.
     */
    Uses uses(Collection<Flow> read) {
        UUID workspaceId = workspace.id();
        List<String> paths = read.stream().flatMap(flow -> flow.draft().boxes().stream())
                .filter(box -> box.kind() == BoxKind.SOURCE && box.source().folder() != null)
                .map(box -> box.source().folder()).distinct().toList();
        return new Uses(agents.all().stream().collect(Collectors.toMap(AgentCard::id, Function.identity(), (a, b) -> a)),
                sources.list().stream().filter(source -> source.provider() != Provider.UPLOAD).map(SourceSummary::id)
                        .collect(Collectors.toUnmodifiableSet()),
                connections.connections(workspaceId).stream().map(PlaudAccess.PlaudConnection::id)
                        .collect(Collectors.toUnmodifiableSet()),
                folders.readingFolders(workspaceId, paths).values().stream()
                        .filter(StoredFileLabels.ReadingFolder::reading).map(StoredFileLabels.ReadingFolder::folder)
                        .collect(Collectors.toUnmodifiableSet()));
    }

    record Uses(Map<UUID, AgentCard> agents, Set<UUID> sources, Set<UUID> connections, Set<String> folders) {

        boolean reads(SourceSettings source) {
            if (source.sourceId() != null) {
                return sources.contains(source.sourceId());
            }
            if (source.connectionId() != null) {
                return connections.contains(source.connectionId());
            }
            return folders.contains(source.folder());
        }
    }

    /**
     * The drawing's own problems, then each source box whose source, connection or folder is gone or can't be read by a
     * flow, and each agent
     * box whose agent is gone, archived, or not published at the version it stays on.
     */
    static List<FlowProblem> problems(Flow flow, Uses uses) {
        List<FlowProblem> problems = new ArrayList<>(flow.draft().problems());
        for (Box box : flow.draft().boxes()) {
            if (box.kind() == BoxKind.SOURCE && !uses.reads(box.source())) {
                problems.add(new FlowProblem(FlowProblem.SOURCE_UNAVAILABLE, box.id()));
            }
            if (box.kind() == BoxKind.AGENT && box.agent().agentId() != null) {
                AgentCard card = uses.agents().get(box.agent().agentId());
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
