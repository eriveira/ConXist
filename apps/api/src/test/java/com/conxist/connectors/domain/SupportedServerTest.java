package com.conxist.connectors.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.Set;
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
    void a_supported_address_with_a_query_is_only_that_query() {
        SupportedServer bitbucket = new SupportedServer("bitbucket", "Bitbucket", SupportedServer.Group.REPOSITORIES,
                URI.create("https://mcp.atlassian.com/v2/mcp?tools=all"), Set.of("listBitbucketRepoCommits"),
                Set.of("read:bitbucket:agent-interface", "offline_access"));
        assertThat(bitbucket.isAt(URI.create("https://mcp.atlassian.com/v2/mcp?tools=all"))).isTrue();
        assertThat(bitbucket.isAt(URI.create("https://mcp.atlassian.com/v2/mcp"))).isFalse();
        assertThat(bitbucket.isAt(URI.create("https://mcp.atlassian.com/v2/mcp?tools=all&x=1"))).isFalse();
        assertThat(bitbucket.isAt(URI.create("https://mcp.atlassian.com/v2/mcp?TOOLS=all"))).isFalse();
        assertThat(bitbucket.isAt(URI.create("https://mcp.atlassian.com/v2/mcp?tools=none"))).isFalse();
    }

    @Test
    void a_sign_in_asks_only_for_the_reads_conxist_names_and_fails_closed_when_none_are_listed() {
        SupportedServer bitbucket = new SupportedServer("bitbucket", "Bitbucket", SupportedServer.Group.REPOSITORIES,
                URI.create("https://mcp.atlassian.com/v2/mcp?tools=all"), Set.of(),
                Set.of("read:bitbucket:agent-interface", "offline_access"));
        assertThat(bitbucket.scope("read:jira-work write:bitbucket:agent-interface read:bitbucket:agent-interface"))
                .isEqualTo("read:bitbucket:agent-interface");
        assertThat(bitbucket.scope("write:jira-work")).isEqualTo("offline_access read:bitbucket:agent-interface");
        assertThat(bitbucket.scope(null)).isEqualTo("offline_access read:bitbucket:agent-interface");
        assertThat(plaud.scope("docs:read")).isEqualTo("docs:read");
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
    void a_repository_starts_as_a_repository_and_a_tool_and_offers_only_its_listed_tools() {
        SupportedServer github = new SupportedServer("github", "GitHub", SupportedServer.Group.REPOSITORIES,
                URI.create("https://api.githubcopilot.com/mcp/"), java.util.Set.of("get_file_contents"));
        assertThat(github.startRoles()).containsExactlyInAnyOrder(ConnectionRole.REPOSITORY, ConnectionRole.TOOL);
        assertThat(github.playable()).containsExactlyInAnyOrder(ConnectionRole.REPOSITORY, ConnectionRole.TOOL);
        assertThat(github.offers("get_file_contents")).isTrue();
        assertThat(github.offers("merge_pull_request")).isFalse();
        assertThat(plaud.offers("anything")).isTrue();
    }

    @Test
    void a_server_that_only_signs_in_takes_no_token() {
        assertThat(plaud.takesTokens()).isFalse();
        assertThat(plaud.takes("anything")).isFalse();
        SupportedServer github = new SupportedServer("github", "GitHub", SupportedServer.Group.REPOSITORIES,
                URI.create("https://api.githubcopilot.com/mcp/"), Set.of(), Set.of(), "github_pat_");
        assertThat(github.takesTokens()).isTrue();
        assertThat(github.takes("github_pat_x")).isTrue();
    }

    @Test
    void another_address_on_the_same_host_is_the_same_service_and_nothing_else_is() {
        SupportedServer bitbucket = new SupportedServer("bitbucket", "Bitbucket", SupportedServer.Group.REPOSITORIES,
                URI.create("https://mcp.atlassian.com/v2/mcp?tools=all"));
        assertThat(bitbucket.sameServiceAs(URI.create("https://mcp.atlassian.com/v1/sse"))).isTrue();
        assertThat(bitbucket.sameServiceAs(URI.create("https://MCP.atlassian.com/v2/mcp"))).isTrue();
        // Its own address is not another one; other hosts, schemes, ports and users are not the service.
        assertThat(bitbucket.sameServiceAs(URI.create("https://mcp.atlassian.com/v2/mcp?tools=all"))).isFalse();
        assertThat(bitbucket.sameServiceAs(URI.create("https://mcp.atlassian.com.evil.test/v2/mcp"))).isFalse();
        assertThat(bitbucket.sameServiceAs(URI.create("http://mcp.atlassian.com/v2/mcp"))).isFalse();
        assertThat(bitbucket.sameServiceAs(URI.create("https://mcp.atlassian.com:8443/v2/mcp"))).isFalse();
        assertThat(bitbucket.sameServiceAs(URI.create("https://x@mcp.atlassian.com/v2/mcp"))).isFalse();
        assertThat(bitbucket.sameServiceAs(null)).isFalse();
    }
}
