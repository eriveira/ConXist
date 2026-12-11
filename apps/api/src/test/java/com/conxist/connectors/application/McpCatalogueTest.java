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
    void a_connection_reads_a_code_host_through_another_address_of_its_service_and_calls_its_tools_there() {
        URI bitbucket = URI.create("https://mcp.atlassian.com/v2/mcp?tools=all");
        URI jira = URI.create("https://mcp.atlassian.com/v2/mcp");
        McpCatalogue withBitbucket = new McpCatalogue(List.of(new SupportedServer("plaud", "Plaud",
                SupportedServer.Group.SOURCES, PLAUD), new SupportedServer("bitbucket", "Bitbucket",
                SupportedServer.Group.REPOSITORIES, bitbucket, Set.of("listBitbucketRepositories"))), false);
        assertThat(withBitbucket.repositoryThrough(jira, bitbucket)).map(SupportedServer::id).contains("bitbucket");
        assertThat(withBitbucket.repositoryThrough(OTHER, bitbucket)).isEmpty();
        assertThat(withBitbucket.repositoryThrough(jira, PLAUD)).isEmpty();
        assertThat(withBitbucket.repositoryThrough(bitbucket, bitbucket)).isEmpty();

        McpServer atlassian = server(jira, Set.of("list_files")).withRoles(Set.of(ConnectionRole.TOOL));
        // Repository comes only from Add, which checks the sign-in; once played it can be taken off.
        assertThat(withBitbucket.playable(atlassian)).containsExactly(ConnectionRole.TOOL);
        assertThat(withBitbucket.view(atlassian)).isEmpty();
        McpServer reading = atlassian.withRoles(Set.of(ConnectionRole.REPOSITORY, ConnectionRole.TOOL));
        assertThat(withBitbucket.playable(reading))
                .containsExactlyInAnyOrder(ConnectionRole.REPOSITORY, ConnectionRole.TOOL);
        assertThat(withBitbucket.view(reading)).contains("bitbucket");
        assertThat(withBitbucket.addressFor(reading, "listBitbucketRepositories")).isEqualTo(bitbucket);
        assertThat(withBitbucket.addressFor(reading, "list_files")).isEqualTo(jira);
    }

    @Test
    void a_code_host_that_played_source_before_repository_was_a_role_plays_repository() {
        URI github = URI.create("https://api.githubcopilot.com/mcp/");
        McpCatalogue withGitHub = new McpCatalogue(List.of(new SupportedServer("github", "GitHub",
                SupportedServer.Group.REPOSITORIES, github)), false);
        assertThat(withGitHub.roles(server(github, Set.of()).withRoles(Set.of(ConnectionRole.SOURCE,
                ConnectionRole.TOOL)))).containsExactlyInAnyOrder(ConnectionRole.REPOSITORY, ConnectionRole.TOOL);
        assertThat(withGitHub.roles(server(github, Set.of())))
                .containsExactlyInAnyOrder(ConnectionRole.REPOSITORY, ConnectionRole.TOOL);
        assertThat(withGitHub.startRoles(github)).containsExactlyInAnyOrder(ConnectionRole.REPOSITORY, ConnectionRole.TOOL);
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
        assertThat(catalogue.playable(server(OTHER, Set.of()))).containsExactly(ConnectionRole.TOOL);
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
