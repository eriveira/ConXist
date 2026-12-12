package com.conxist.flows.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FlowGraphTest {

    private static final UUID AGENT = UUID.fromString("00000000-0000-0000-0000-0000000000a1");

    private static final UUID SOURCE = UUID.fromString("00000000-0000-0000-0000-0000000000b1");

    private final Box start = Box.source("start", 0, 0, SourceSettings.source(SOURCE));
    private final Box summarizer = Box.agent("summarizer", 200, 0, new AgentStep(AGENT));
    private final Box writer = Box.agent("writer", 400, 0, new AgentStep(AGENT));
    private final Box save = Box.save("save", 600, 0, new SaveSettings("requirements/", null, null));

    @Test
    void a_source_agents_and_a_save_connected_forward_have_no_problems() {
        FlowGraph graph = new FlowGraph(List.of(start, summarizer, writer, save), List.of(
                new Line("start", "summarizer"), new Line("summarizer", "writer"), new Line("writer", "save")));

        assertThat(graph.problems()).isEmpty();
    }

    @Test
    void one_agent_can_feed_two_and_two_can_feed_one() {
        Box other = Box.agent("other", 400, 200, new AgentStep(AGENT));
        Box join = Box.agent("join", 600, 100, new AgentStep(AGENT));

        FlowGraph graph = new FlowGraph(List.of(start, summarizer, writer, other, join), List.of(
                new Line("start", "summarizer"), new Line("summarizer", "writer"), new Line("summarizer", "other"),
                new Line("writer", "join"), new Line("other", "join")));

        assertThat(graph.problems()).isEmpty();
    }

    @Test
    void lines_that_cannot_work_are_refused_with_the_reason() {
        List<Box> boxes = List.of(start, summarizer, writer, save);
        assertRefused(boxes, List.of(new Line("summarizer", "summarizer")), "flow.line.self");
        assertRefused(boxes, List.of(new Line("summarizer", "start")), "flow.line.into-source");
        assertRefused(boxes, List.of(new Line("writer", "save"), new Line("save", "summarizer")),
                "flow.line.out-of-save");
        assertRefused(boxes, List.of(new Line("start", "save")), "flow.line.source-to-save");
        assertRefused(boxes, List.of(new Line("start", "writer"), new Line("start", "writer")), "flow.line.twice");
        assertRefused(boxes, List.of(new Line("writer", "save"), new Line("summarizer", "save")),
                "flow.line.save-takes-one");
        assertRefused(boxes, List.of(new Line("summarizer", "writer"), new Line("writer", "summarizer")),
                "flow.line.loop");
        assertRefused(boxes, List.of(new Line("start", "nowhere")), "flow.line-unknown-box");
        assertThatThrownBy(() -> new FlowGraph(List.of(start, Box.source("again", 0, 200, SourceSettings.source(SOURCE))),
                List.of())).hasFieldOrPropertyWithValue("code", "flow.source-twice");
        UUID live = UUID.randomUUID();
        assertThatThrownBy(() -> new FlowGraph(List.of(Box.source("a", 0, 0, SourceSettings.connection(live)),
                Box.source("b", 0, 200, SourceSettings.connection(live))), List.of()))
                .hasFieldOrPropertyWithValue("code", "flow.source-twice");
    }

    @Test
    void a_repository_is_read_once_for_its_pull_requests_and_once_for_the_commits_of_each_branch() {
        UUID github = UUID.randomUUID();
        RepositoryRead pulls = new RepositoryRead("acme/web-app", RepositoryRead.Reads.PULL_REQUESTS, null);
        RepositoryRead main = new RepositoryRead("acme/web-app", RepositoryRead.Reads.COMMITS, "main");
        RepositoryRead release = new RepositoryRead("acme/web-app", RepositoryRead.Reads.COMMITS, "release/4.2");
        FlowGraph graph = new FlowGraph(List.of(Box.source("a", 0, 0, SourceSettings.repository(github, pulls)),
                Box.source("b", 0, 200, SourceSettings.repository(github, main)),
                Box.source("c", 0, 400, SourceSettings.repository(github, release))), List.of());
        assertThat(graph.problems()).isEmpty();
        assertThatThrownBy(() -> new FlowGraph(List.of(Box.source("a", 0, 0, SourceSettings.repository(github, main)),
                Box.source("b", 0, 200, SourceSettings.repository(github, main))), List.of()))
                .hasFieldOrPropertyWithValue("code", "flow.source-twice");
        assertThatThrownBy(() -> SourceSettings.repository(null, pulls)).hasFieldOrPropertyWithValue("code", "flow.source-invalid");
        for (String name : List.of("acme", "acme/../web", "acme/web app", "/web-app")) {
            assertThatThrownBy(() -> new RepositoryRead(name, RepositoryRead.Reads.PULL_REQUESTS, null))
                    .hasFieldOrPropertyWithValue("code", "flow.repository-invalid");
        }
        assertThatThrownBy(() -> new RepositoryRead("acme/web-app", RepositoryRead.Reads.COMMITS, "../main"))
                .hasFieldOrPropertyWithValue("code", "flow.branch-invalid");
        assertThat(new RepositoryRead(" ", null, "main")).isEqualTo(RepositoryRead.NOT_PICKED);
    }

    @Test
    void a_gate_checks_one_agents_answer_and_holds_back_what_comes_after() {
        Box check = Box.gate("check", 400, 0, null);
        List<Box> boxes = List.of(start, summarizer, check, save);

        FlowGraph checked = new FlowGraph(boxes, List.of(new Line("start", "summarizer"),
                new Line("summarizer", "check"), new Line("check", "save")));
        assertThat(checked.problems()).isEmpty();
        assertThat(check.gate()).isEqualTo(new GateSettings("Check the answer", "", 48));

        FlowGraph nothingAfter = new FlowGraph(boxes, List.of(new Line("start", "summarizer"),
                new Line("summarizer", "check")));
        assertThat(nothingAfter.problems()).extracting(FlowProblem::code, FlowProblem::boxId)
                .containsExactly(tuple("nothing-after", "check"), tuple("nothing-in", "save"));

        assertRefused(boxes, List.of(new Line("start", "check")), "flow.line.source-to-gate");
        assertRefused(List.of(start, summarizer, writer, check), List.of(new Line("summarizer", "check"),
                new Line("writer", "check")), "flow.line.gate-takes-one");
        assertRefused(boxes, List.of(new Line("summarizer", "check"), new Line("check", "summarizer")),
                "flow.line.loop");
    }

    @Test
    void a_gate_waits_from_one_hour_to_seven_days_and_keeps_short_texts() {
        assertThat(new GateSettings("  ", null, 0)).isEqualTo(GateSettings.DEFAULT);
        assertThat(new GateSettings("Approve", " Names ", 1).lookFor()).isEqualTo("Names");
        assertThat(new GateSettings("Approve", "", 168).waitHours()).isEqualTo(168);
        assertThatThrownBy(() -> new GateSettings("Approve", "", 169))
                .hasFieldOrPropertyWithValue("code", "flow.gate-wait-invalid");
        assertThatThrownBy(() -> new GateSettings("x".repeat(81), "", 1))
                .hasFieldOrPropertyWithValue("code", "flow.gate-name-invalid");
        assertThatThrownBy(() -> new GateSettings("Approve", "x".repeat(501), 1))
                .hasFieldOrPropertyWithValue("code", "flow.gate-look-for-invalid");
        assertThat(Box.agent("a", 0, 0, null).gate()).isNull();
    }

    @Test
    void a_line_can_be_checked_before_it_is_drawn() {
        FlowGraph graph = new FlowGraph(List.of(start, summarizer, writer),
                List.of(new Line("start", "summarizer"), new Line("summarizer", "writer")));

        assertThat(graph.refusal(writer, summarizer)).contains("loop");
        assertThat(graph.refusal(start, writer)).isEmpty();
    }

    @Test
    void an_unfinished_drawing_is_kept_and_says_what_is_missing() {
        Box files = Box.source("files", 0, 200, SourceSettings.folder("inbox"));
        Box empty = Box.agent("empty", 200, 200, AgentStep.NONE);
        Box noFolder = Box.save("nofolder", 400, 200, SaveSettings.EMPTY);

        FlowGraph graph = new FlowGraph(List.of(files, start, empty, noFolder), List.of(new Line("files", "empty")));

        assertThat(files.source().folder()).isEqualTo("inbox/");
        assertThat(graph.problems()).extracting(FlowProblem::code, FlowProblem::boxId).containsExactly(
                tuple("agent-not-picked", "empty"),
                tuple("nothing-in", "nofolder"),
                tuple("folder-not-picked", "nofolder"));
        assertThat(FlowGraph.EMPTY.problems()).extracting(FlowProblem::code).containsExactly("source-missing");
        assertThat(new FlowGraph(List.of(empty), List.of()).problems()).extracting(FlowProblem::code)
                .containsExactly("source-missing", "nothing-in", "agent-not-picked");
    }

    @Test
    void a_source_reads_one_source_one_connection_or_one_folder() {
        assertThatThrownBy(() -> new SourceSettings(null, null, null)).hasFieldOrPropertyWithValue("code", "flow.source-invalid");
        assertThatThrownBy(() -> new SourceSettings(SOURCE, "inbox/", null))
                .hasFieldOrPropertyWithValue("code", "flow.source-invalid");
        assertThatThrownBy(() -> new SourceSettings(SOURCE, null, SOURCE))
                .hasFieldOrPropertyWithValue("code", "flow.source-invalid");
        assertThat(SourceSettings.connection(SOURCE).connectionId()).isEqualTo(SOURCE);
        assertThatThrownBy(() -> SourceSettings.folder("../x/")).hasFieldOrPropertyWithValue("code", "flow.folder-invalid");
        assertThatThrownBy(() -> new Box("s", BoxKind.SOURCE, 0, 0, null, null, null))
                .hasFieldOrPropertyWithValue("code", "flow.source-invalid");
    }

    @Test
    void a_box_keeps_only_the_settings_of_its_kind_and_stays_on_the_canvas() {
        Box box = new Box("b1", BoxKind.AGENT, -50, 9_000, SourceSettings.source(SOURCE), new AgentStep(AGENT),
                SaveSettings.EMPTY);

        assertThat(box.source()).isNull();
        assertThat(box.save()).isNull();
        assertThat(box.x()).isZero();
        assertThat(box.y()).isEqualTo(Box.MAX_POSITION);
    }

    @Test
    void a_flow_runs_on_new_items_unless_set_and_keeps_a_schedule_only_when_scheduled() {
        assertThat(new FlowRuns(null, null, null)).isEqualTo(FlowRuns.NEW_ITEMS);
        assertThat(new FlowRuns(FlowRuns.On.SCHEDULE, null, null).schedule()).isEqualTo(Schedule.WEEKDAYS_AT_NINE);
        assertThat(new FlowRuns(FlowRuns.On.BY_HAND, Schedule.WEEKDAYS_AT_NINE, null).schedule()).isNull();
        assertThat(new FlowGraph(null, null, null).runs()).isEqualTo(FlowRuns.NEW_ITEMS);
    }

    @Test
    void folders_and_file_names_stay_inside_the_workspace_storage() {
        assertThat(new SaveSettings("requirements", "{date}.md", null).folder()).isEqualTo("requirements/");
        for (String folder : List.of("../secrets/", "/abs/", "a/../b/", ".conxist/", ".ConXist/x/", "a//b/", "a\\b/", "./a/",
                "re\u200Bquirements/", "a\u202Eb/", "a\u0085b/", "x".repeat(256) + "/")) {
            assertThatThrownBy(() -> new SaveSettings(folder, null, null))
                    .hasFieldOrPropertyWithValue("code", "flow.folder-invalid");
        }
        for (String name : List.of("a/b.md", ".hidden", "x".repeat(121), "report\u202Egpj.md", "a\u200Bb.md", "a\\b.md")) {
            assertThatThrownBy(() -> new SaveSettings("notes/", name, null))
                    .hasFieldOrPropertyWithValue("code", "flow.file-name-invalid");
        }
    }

    @Test
    void a_flow_has_a_name_and_saving_the_same_flow_changes_nothing() {
        Flow flow = Flow.create(UUID.randomUUID(), UUID.randomUUID(), "  Product meetings ", null,
                java.time.Instant.EPOCH);

        assertThat(flow.name()).isEqualTo("Product meetings");
        assertThat(flow.change("Product meetings", "", FlowGraph.EMPTY, java.time.Instant.now())).isSameAs(flow);
        assertThat(flow.change("Renamed", "", FlowGraph.EMPTY, java.time.Instant.now()).revision()).isEqualTo(2);
        assertThatThrownBy(() -> Flow.create(UUID.randomUUID(), UUID.randomUUID(), " ", null, java.time.Instant.EPOCH))
                .hasFieldOrPropertyWithValue("code", "flow.name-required");
    }

    private static void assertRefused(List<Box> boxes, List<Line> lines, String code) {
        assertThatThrownBy(() -> new FlowGraph(boxes, lines)).isInstanceOf(InvalidFlow.class)
                .hasFieldOrPropertyWithValue("code", code);
    }
}
