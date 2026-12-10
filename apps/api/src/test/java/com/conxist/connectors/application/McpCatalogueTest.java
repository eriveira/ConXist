package com.conxist.connectors.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import com.conxist.connectors.domain.ConnectionRole;
import com.conxist.connectors.domain.McpAuth;
import com.conxist.connectors.domain.McpServer;
import com.conxist.connectors.domain.McpTool;
import com.conxist.connectors.domain.SupportedServer;
import org.junit.jupiter.api.Test;

class McpCatalogueTest {

    private static final URI PLAUD = URI.create("https://mcp.plaud.ai/mcp");
    private static final URI OTHER = URI.create("https://mcp.acme.test/mcp");
    private final McpCatalogue catalogue = new McpCatalogue(
            List.of(new SupportedServer("plaud", "Plaud", SupportedServer.Group.SOURCES, PLAUD)), false);

    @Test
    void a_connection_moves_only_to_a_supported_address_of_its_own_service_and_never_from_a_supported_one() {
        URI bitbucket = URI.create("https://mcp.atlassian.com/v2/mcp?tools=all");
        URI jira = URI.create("https://mcp.atlassian.com/v2/mcp");
        McpCatalogue withBitbucket = new McpCatalogue(List.of(new SupportedServer("plaud", "Plaud",
                SupportedServer.Group.SOURCES, PLAUD), new SupportedServer("bitbucket", "Bitbucket",
                SupportedServer.Group.REPOSITORIES, bitbucket)), false);
        assertThat(withBitbucket.movesTo(jira, bitbucket)).map(SupportedServer::id).contains("bitbucket");
        assertThat(withBitbucket.movesTo(OTHER, bitbucket)).isEmpty();
        assertThat(withBitbucket.movesTo(jira, PLAUD)).isEmpty();
        assertThat(withBitbucket.movesTo(jira, OTHER)).isEmpty();
        assertThat(withBitbucket.movesTo(bitbucket, bitbucket)).isEmpty();
    }

    @Test
    void a_server_added_before_roles_plays_what_it_did() {
        assertThat(catalogue.roles(server(PLAUD, Set.of())))
                .containsExactlyInAnyOrder(ConnectionRole.SOURCE, ConnectionRole.TOOL);
        assertThat(catalogue.roles(server(OTHER, Set.of("list_files")))).containsExactly(ConnectionRole.TOOL);
        assertThat(catalogue.plays(server(OTHER, Set.of()), ConnectionRole.SOURCE)).isFalse();
        assertThat(catalogue.plays(server(PLAUD, Set.of()), ConnectionRole.STORAGE)).isFalse();
    }

    @Test
    void roles_a_person_gave_win_and_a_server_without_a_view_only_serves_agents() {
        assertThat(catalogue.roles(server(PLAUD, Set.of("list_files")).withRoles(Set.of(ConnectionRole.SOURCE))))
                .containsExactly(ConnectionRole.SOURCE);
        assertThat(catalogue.playable(OTHER)).containsExactly(ConnectionRole.TOOL);
        assertThat(catalogue.startRoles(OTHER)).containsExactly(ConnectionRole.TOOL);
        assertThat(catalogue.startRoles(PLAUD)).containsExactly(ConnectionRole.SOURCE);
    }

    @Test
    void a_supported_server_offers_only_its_listed_tools_and_any_other_server_all_of_its_own() {
        URI github = URI.create("https://api.githubcopilot.com/mcp/");
        McpCatalogue withGitHub = new McpCatalogue(List.of(new SupportedServer("github", "GitHub",
                SupportedServer.Group.REPOSITORIES, github, Set.of("list_files"))), false);
        McpTool merge = new McpTool("merge_pull_request", "Merge", "Merges", false, Map.of("type", "object"), false);
        McpTool read = new McpTool("list_files", "List", "Lists", true, Map.of("type", "object"), false);
        McpGateway.ServerFacts facts = new McpGateway.ServerFacts("github", "GitHub", null, List.of(read, merge));

        assertThat(withGitHub.offered(github, facts).tools()).containsExactly(read);
        assertThat(withGitHub.offered(OTHER, facts).tools()).containsExactly(read, merge);
        // A tool kept before ConXist stopped offering it is refused at the call too.
        McpServer kept = McpServer.add(UUID.randomUUID(), UUID.randomUUID(), "GitHub", github, McpAuth.OAUTH, null,
                List.of(read, merge), Set.of("list_files", "merge_pull_request"), Instant.parse("2026-11-29T10:00:00Z"));
        assertThat(withGitHub.offers(kept, "merge_pull_request")).isFalse();
        assertThat(withGitHub.offers(kept, "list_files")).isTrue();
        assertThat(withGitHub.offers(server(OTHER, Set.of()), "merge_pull_request")).isTrue();
    }

    @Test
    void a_tool_on_conxists_own_list_is_a_read_and_the_list_is_kept_while_it_is_read() {
        URI bitbucket = URI.create("https://mcp.atlassian.com/v2/mcp?tools=all");
        McpCatalogue catalogue = new McpCatalogue(List.of(new SupportedServer("bitbucket", "Bitbucket",
                SupportedServer.Group.REPOSITORIES, bitbucket, Set.of("listBitbucketRepoCommits"))), false);
        McpTool unmarked = new McpTool("listBitbucketRepoCommits", "", "Lists", false, Map.of("type", "object"), false);
        McpGateway.ServerFacts facts = new McpGateway.ServerFacts("atlassian", "Atlassian", null, List.of(unmarked));

        assertThat(catalogue.offered(bitbucket, facts).tools().getFirst().readOnly()).isTrue();
        assertThat(catalogue.keeps(bitbucket).test("listBitbucketRepoCommits")).isTrue();
        assertThat(catalogue.keeps(bitbucket).test("getJiraIssue")).isFalse();
        // Without ?tools=all it is another address, so not Bitbucket's.
        assertThat(catalogue.at(URI.create("https://mcp.atlassian.com/v2/mcp"))).isEmpty();
        assertThat(catalogue.keeps(OTHER).test("anything")).isTrue();
    }

    private static McpServer server(URI address, Set<String> allowed) {
        return McpServer.add(UUID.randomUUID(), UUID.randomUUID(), "Server", address, McpAuth.NONE, null,
                List.of(new McpTool("list_files", "List", "Lists", true, Map.of("type", "object"), false)), allowed,
                Instant.parse("2026-11-29T10:00:00Z"));
    }
}
