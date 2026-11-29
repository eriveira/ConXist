package com.conxist.connectors.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class StorageReachTest {

    private static final String SOURCE = "11111111-1111-1111-1111-111111111111/";
    private final StorageReach reach = new StorageReach(
            List.of(new AgentFolder(SOURCE, false), new AgentFolder("agents/", true), new AgentFolder("contracts/", false)),
            List.of(SOURCE), List.of("agents/digests/"), List.of(SOURCE));

    @Test
    void reads_only_what_both_the_workspace_and_the_agent_picked() {
        assertThat(reach.canRead(SOURCE + "notes.md")).isTrue();
        assertThat(reach.canRead("agents/digests/a.md")).isTrue();
        assertThat(reach.canRead("agents/other.md")).as("the agent picked only digests/").isFalse();
        assertThat(reach.canRead("contracts/vendor.pdf")).as("the workspace allows it, the agent did not pick it").isFalse();
        assertThat(reach.canRead("agentsx/a.md")).isFalse();
        assertThat(reach.starts()).containsExactly(SOURCE, "agents/digests/");
    }

    @Test
    void writes_only_in_its_write_folders_inside_a_writable_one_never_a_sources_or_conxists() {
        assertThat(reach.canWrite("agents/digests/a.md")).isTrue();
        assertThat(reach.canWrite(SOURCE + "summary.md")).isFalse();
        assertThat(new StorageReach(List.of(new AgentFolder(SOURCE, true)), List.of(), List.of(SOURCE), List.of(SOURCE))
                .canWrite(SOURCE + "x.md")).as("a source's folder, even if marked writable").isFalse();
        assertThat(new StorageReach(List.of(new AgentFolder("contracts/", false)), List.of(), List.of("contracts/"),
                List.of()).canWrite("contracts/x.md")).as("a folder the workspace lets agents only read").isFalse();
        assertThat(new StorageReach(List.of(new AgentFolder(".conxist/", true)), List.of(), List.of(".conxist/"),
                List.of()).canWrite(".conxist/memory.md")).isFalse();
    }
}
