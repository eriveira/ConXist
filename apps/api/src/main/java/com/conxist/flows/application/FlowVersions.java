package com.conxist.flows.application;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.conxist.flows.domain.Flow;
import com.conxist.flows.domain.FlowGraph;
import com.conxist.flows.domain.FlowVersion;
import com.conxist.platform.Conflict;
import com.conxist.platform.NotFound;
import com.conxist.platform.RuleViolation;

/**
 * Publish, the flow's versions, and putting a version back into the draft (ADR 0057). The draft is what the person
 * edits; Publish keeps it as the next number, and the newest version is live.
 */
public final class FlowVersions {

    private final FlowBook book;

    public FlowVersions(FlowBook book) {
        this.book = book;
    }

    /** Keeps the draft, as the person saw it, as the flow's next version, once nothing needs attention. */
    public FlowView publish(UUID flowId, long expectedRevision, String note) {
        return book.inTransaction(() -> {
            Flow flow = book.load(flowId, expectedRevision);
            FlowView view = book.view(flow);
            if (flow.draft().boxes().isEmpty()) {
                throw new RuleViolation("flow-version.empty", "Add a source and an agent before you publish.");
            }
            if (!view.problems().isEmpty()) {
                throw new RuleViolation("flow-version.needs-attention", "Fix what this flow lists before you publish.");
            }
            if (!view.changed()) {
                throw new Conflict("flow-version.nothing-new", "The draft does what v" + view.liveVersion()
                        + " does already. Change it before you publish.");
            }
            book.versions().insert(new FlowVersion(flow.id(), flow.workspaceId(), view.liveVersion() + 1, flow.draft(),
                    note, book.clock().instant()));
            return book.view(flow);
        });
    }

    /** The flow's versions, newest first, with how many runs each had. */
    public List<VersionSummary> list(UUID flowId) {
        Flow flow = book.load(flowId);
        Map<Integer, Integer> runs = book.versions().runCounts(flow.workspaceId(), flowId);
        return book.versions().list(flow.workspaceId(), flowId).stream()
                .map(version -> new VersionSummary(version.number(), version.note(), version.publishedAt(),
                        runs.getOrDefault(version.number(), 0)))
                .toList();
    }

    /** One version's drawing, to show it read only. */
    public VersionView read(UUID flowId, int number) {
        Flow flow = book.load(flowId);
        FlowVersion version = find(flow, number);
        return new VersionView(version.number(), version.note(), version.publishedAt(), version.graph());
    }

    /**
     * Puts a version's drawing into the draft, if the flow is still as the person saw it. Restoring the live version
     * throws away the draft's changes.
     */
    public FlowView restore(UUID flowId, int number, long expectedRevision) {
        return book.inTransaction(() -> {
            Flow flow = book.load(flowId, expectedRevision);
            FlowGraph graph = find(flow, number).graph();
            Flow changed = flow.change(flow.name(), flow.description(), graph, book.clock().instant());
            book.save(flow, changed);
            return book.view(changed);
        });
    }

    private FlowVersion find(Flow flow, int number) {
        return book.versions().find(flow.workspaceId(), flow.id(), number)
                .orElseThrow(() -> new NotFound("flow-version.not-found", "This version no longer exists."));
    }

    /** @param runs how many runs ran this version */
    public record VersionSummary(int number, String note, Instant publishedAt, int runs) {
    }

    public record VersionView(int number, String note, Instant publishedAt, FlowGraph graph) {
    }
}
