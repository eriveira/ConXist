package com.conxist.connectors.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SupportedServerTest {

    private final SupportedServer plaud = new SupportedServer("plaud", "Plaud", SupportedServer.Group.SOURCES,
            URI.create("https://mcp.plaud.ai/mcp"));

    @ParameterizedTest
    @ValueSource(strings = {"https://mcp.plaud.ai/mcp", "https://MCP.Plaud.AI/mcp", "https://mcp.plaud.ai/mcp/",
            "https://mcp.plaud.ai:443/mcp", "HTTPS://mcp.plaud.ai/mcp"})
    void the_same_server_written_another_way_is_still_it(String address) {
        assertThat(plaud.isAt(URI.create(address))).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://mcp.plaud.ai.evil.test/mcp", "https://evil.test/mcp", "http://mcp.plaud.ai/mcp",
            "https://mcp.plaud.ai:8443/mcp", "https://mcp.plaud.ai/other", "https://mcp.plaud.ai/mcp/extra",
            "https://x@mcp.plaud.ai/mcp", "https://mcp.plaud.ai/mcp?a=b", "https://mcp.plaud.ai/mcp#top",
            "https://mcp.plaud.ai./mcp"})
    void any_other_address_is_not(String address) {
        assertThat(plaud.isAt(URI.create(address))).isFalse();
    }

    @Test
    void no_address_is_not_it() {
        assertThat(plaud.isAt(null)).isFalse();
    }

    @Test
    void a_source_can_also_be_a_tool_but_starts_as_a_source_only() {
        assertThat(plaud.playable()).containsExactlyInAnyOrder(ConnectionRole.SOURCE, ConnectionRole.TOOL);
        assertThat(plaud.startRoles()).containsExactly(ConnectionRole.SOURCE);
    }

    @Test
    void a_repository_starts_as_a_source_and_a_tool_and_offers_only_its_listed_tools() {
        SupportedServer github = new SupportedServer("github", "GitHub", SupportedServer.Group.REPOSITORIES,
                URI.create("https://api.githubcopilot.com/mcp/"), java.util.Set.of("get_file_contents"));
        assertThat(github.startRoles()).containsExactlyInAnyOrder(ConnectionRole.SOURCE, ConnectionRole.TOOL);
        assertThat(github.offers("get_file_contents")).isTrue();
        assertThat(github.offers("merge_pull_request")).isFalse();
        assertThat(plaud.offers("anything")).isTrue();
    }
}
