package com.conxist.flows.adapter.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import com.conxist.flows.domain.AgentStep;
import com.conxist.flows.domain.Box;
import com.conxist.flows.domain.BoxKind;
import com.conxist.flows.domain.FlowGraph;
import com.conxist.flows.domain.FlowRuns;
import com.conxist.flows.domain.Line;
import com.conxist.flows.domain.GateSettings;
import com.conxist.flows.domain.RepositoryRead;
import com.conxist.flows.domain.SaveSettings;
import com.conxist.flows.domain.Schedule;
import com.conxist.flows.domain.SourceSettings;
import org.junit.jupiter.api.Test;

class JsonFlowGraphsTest {

    private static final UUID SOURCE = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID AGENT = UUID.fromString("00000000-0000-0000-0000-0000000000a1");

    private final JsonFlowGraphs graphs = new JsonFlowGraphs();

    @Test
    void a_drawing_reads_back_as_it_was_written() {
        FlowGraph graph = new FlowGraph(
                new FlowRuns(FlowRuns.On.SCHEDULE, new Schedule(Schedule.Repeats.WEEKDAYS, LocalTime.of(8, 30)),
                        LocalDate.of(2027, 3, 31)),
                List.of(Box.source("meetings", 20, 100, SourceSettings.source(SOURCE)),
                        Box.source("files", 20, 260, SourceSettings.folder("inbox/")),
                        Box.source("live", 20, 420, SourceSettings.connection(AGENT)),
                        Box.source("repo", 20, 580, SourceSettings.repository(AGENT,
                                new RepositoryRead("acme/web-app", RepositoryRead.Reads.COMMITS, "release/4.2"))),
                        Box.agent("agent", 260, 100, new AgentStep(AGENT)),
                        Box.gate("check", 380, 100, new GateSettings("Check the requirements",
                                "Every requirement names who asked for it", 24)),
                        Box.save("save", 500, 100, new SaveSettings("requirements/", "{date}.md", null))),
                List.of(new Line("meetings", "agent"), new Line("files", "agent"), new Line("live", "agent"), new Line("repo", "agent"),
                        new Line("agent", "check"), new Line("check", "save")));

        assertThat(graphs.read(graphs.write(graph))).isEqualTo(graph);
    }

    @Test
    void a_drawing_saved_with_start_boxes_reads_as_sources_and_when_the_flow_runs() {
        String meetingKept = """
                {"v":1,"boxes":[
                 {"id":"start","kind":"START","x":20,"y":100,"start":{"on":"MEETING_KEPT","sourceId":"%s","until":"2027-01-31"}},
                 {"id":"agent","kind":"AGENT","x":260,"y":100,"agent":{"agentId":"%s","version":1}}],
                 "lines":[{"from":"start","to":"agent"}]}
                """.formatted(SOURCE, AGENT);
        FlowGraph graph = graphs.read(meetingKept);

        assertThat(graph.runs()).isEqualTo(new FlowRuns(FlowRuns.On.NEW_ITEMS, null, LocalDate.of(2027, 1, 31)));
        assertThat(graph.boxes()).extracting(Box::kind).containsExactly(BoxKind.SOURCE, BoxKind.AGENT);
        assertThat(graph.boxes().getFirst().source()).isEqualTo(SourceSettings.source(SOURCE));
        assertThat(graph.lines()).containsExactly(new Line("start", "agent"));

        String scheduled = """
                {"v":1,"boxes":[
                 {"id":"start","kind":"START","x":20,"y":100,"start":{"on":"SCHEDULE","repeats":"WEEKDAYS","at":"09:00"}},
                 {"id":"agent","kind":"AGENT","x":260,"y":100,"agent":{"agentId":"%s","version":1}}],
                 "lines":[{"from":"start","to":"agent"}]}
                """.formatted(AGENT);
        FlowGraph fromSchedule = graphs.read(scheduled);

        assertThat(fromSchedule.runs().on()).isEqualTo(FlowRuns.On.SCHEDULE);
        assertThat(fromSchedule.runs().schedule()).isEqualTo(Schedule.WEEKDAYS_AT_NINE);
        assertThat(fromSchedule.boxes()).extracting(Box::id).containsExactly("agent");
        assertThat(fromSchedule.lines()).isEmpty();
    }

    @Test
    void older_starts_that_read_a_folder_or_run_by_hand_keep_what_they_said() {
        String files = """
                {"v":1,"boxes":[
                 {"id":"s1","kind":"START","x":20,"y":100,"start":{"on":"FILE_LANDS","folder":"inbox/","until":"2027-02-01"}},
                 {"id":"s2","kind":"START","x":20,"y":300,"start":{"on":"MEETING_KEPT"}},
                 {"id":"s3","kind":"START","x":20,"y":500,"start":{"on":"FILE_LANDS","folder":"inbox/"}},
                 {"id":"agent","kind":"AGENT","x":260,"y":100,"agent":{"agentId":"%s","version":1}}],
                 "lines":[{"from":"s1","to":"agent"},{"from":"s2","to":"agent"},{"from":"s3","to":"agent"}]}
                """.formatted(AGENT);
        FlowGraph graph = graphs.read(files);

        // A start that waited on any source can't say what it reads, so the flow runs only by hand, to the earliest end.
        assertThat(graph.runs()).isEqualTo(new FlowRuns(FlowRuns.On.BY_HAND, null, LocalDate.of(2027, 2, 1)));
        // Any source has nothing to read, and a second start on the same folder would read it twice: both go.
        assertThat(graph.boxes()).extracting(Box::id).containsExactly("s1", "agent");
        assertThat(graph.boxes().getFirst().source()).isEqualTo(SourceSettings.folder("inbox/"));
        assertThat(graph.lines()).containsExactly(new Line("s1", "agent"));

        FlowGraph byHand = graphs.read("""
                {"v":1,"boxes":[{"id":"s1","kind":"START","x":20,"y":100,"start":{"on":"BY_HAND","until":"2027-05-01"}}],"lines":[]}
                """);
        assertThat(byHand.runs()).isEqualTo(new FlowRuns(FlowRuns.On.BY_HAND, null, LocalDate.of(2027, 5, 1)));
        assertThat(byHand.boxes()).isEmpty();
    }

    @Test
    void older_starts_that_disagree_run_only_by_hand() {
        FlowGraph graph = graphs.read("""
                {"v":1,"boxes":[
                 {"id":"s1","kind":"START","x":20,"y":100,"start":{"on":"MEETING_KEPT","sourceId":"%s","until":"2027-06-01"}},
                 {"id":"s2","kind":"START","x":20,"y":300,"start":{"on":"SCHEDULE","repeats":"DAILY","at":"07:00","until":"2027-04-01"}}],
                 "lines":[]}
                """.formatted(SOURCE));

        assertThat(graph.runs()).isEqualTo(new FlowRuns(FlowRuns.On.BY_HAND, null, LocalDate.of(2027, 4, 1)));
        assertThat(graph.boxes()).extracting(Box::id).containsExactly("s1");
    }

    @Test
    void a_shape_it_does_not_know_is_not_read_as_something_else() {
        assertThatThrownBy(() -> graphs.read("{\"v\":9,\"boxes\":[],\"lines\":[]}")).isInstanceOf(IllegalStateException.class);
    }
}
