package com.conxist.flows.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FlowGraphTest {

    private static final UUID AGENT = UUID.fromString("00000000-0000-0000-0000-0000000000a1");

    private final Box start = Box.start("start", 0, 0, StartSettings.of(StartOn.MEETING_KEPT));
    private final Box summarizer = Box.agent("summarizer", 200, 0, new AgentStep(AGENT, 3));
    private final Box writer = Box.agent("writer", 400, 0, new AgentStep(AGENT, 2));
    private final Box save = Box.save("save", 600, 0, new SaveSettings("requirements/", null, null));

    @Test
    void a_start_agents_and_a_save_connected_forward_have_no_problems() {
        FlowGraph graph = new FlowGraph(List.of(start, summarizer, writer, save), List.of(
                new Line("start", "summarizer"), new Line("summarizer", "writer"), new Line("writer", "save")));

        assertThat(graph.problems()).isEmpty();
    }

    @Test
    void one_agent_can_feed_two_and_two_can_feed_one() {
        Box other = Box.agent("other", 400, 200, new AgentStep(AGENT, 1));
        Box join = Box.agent("join", 600, 100, new AgentStep(AGENT, 1));

        FlowGraph graph = new FlowGraph(List.of(start, summarizer, writer, other, join), List.of(
                new Line("start", "summarizer"), new Line("summarizer", "writer"), new Line("summarizer", "other"),
                new Line("writer", "join"), new Line("other", "join")));

        assertThat(graph.problems()).isEmpty();
    }

    @Test
    void lines_that_cannot_work_are_refused_with_the_reason() {
        List<Box> boxes = List.of(start, summarizer, writer, save);
        assertRefused(boxes, List.of(new Line("summarizer", "summarizer")), "flow.line.self");
        assertRefused(boxes, List.of(new Line("summarizer", "start")), "flow.line.into-start");
        assertRefused(boxes, List.of(new Line("writer", "save"), new Line("save", "summarizer")),
                "flow.line.out-of-save");
        assertRefused(boxes, List.of(new Line("start", "save")), "flow.line.start-to-save");
        assertRefused(boxes, List.of(new Line("start", "writer"), new Line("start", "writer")), "flow.line.twice");
        assertRefused(boxes, List.of(new Line("writer", "save"), new Line("summarizer", "save")),
                "flow.line.save-takes-one");
        assertRefused(boxes, List.of(new Line("summarizer", "writer"), new Line("writer", "summarizer")),
                "flow.line.loop");
        assertRefused(boxes, List.of(new Line("start", "nowhere")), "flow.line-unknown-box");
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
        Box secondStart = Box.start("again", 0, 200, StartSettings.of(StartOn.FILE_LANDS));
        Box empty = Box.agent("empty", 200, 200, AgentStep.NONE);
        Box noFolder = Box.save("nofolder", 400, 200, SaveSettings.EMPTY);

        FlowGraph graph = new FlowGraph(List.of(secondStart, start, empty, noFolder),
                List.of(new Line("again", "empty")));

        assertThat(graph.problems()).extracting(FlowProblem::code, FlowProblem::boxId).containsExactly(
                tuple("start-twice", "start"),
                tuple("folder-not-picked", "again"),
                tuple("agent-not-picked", "empty"),
                tuple("nothing-in", "nofolder"),
                tuple("folder-not-picked", "nofolder"));
        assertThat(FlowGraph.EMPTY.problems()).extracting(FlowProblem::code).containsExactly("start-missing");
    }

    @Test
    void a_box_keeps_only_the_settings_of_its_kind_and_stays_on_the_canvas() {
        Box box = new Box("b1", BoxKind.AGENT, -50, 9_000, StartSettings.BY_HAND, new AgentStep(AGENT, 1),
                SaveSettings.EMPTY);

        assertThat(box.start()).isNull();
        assertThat(box.save()).isNull();
        assertThat(box.x()).isZero();
        assertThat(box.y()).isEqualTo(Box.MAX_POSITION);
        StartSettings schedule = new StartSettings(StartOn.SCHEDULE, AGENT, "notes/", null, null);
        assertThat(schedule.sourceId()).isNull();
        assertThat(schedule.folder()).isNull();
        assertThat(schedule.schedule()).isEqualTo(Schedule.WEEKDAYS_AT_NINE);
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
