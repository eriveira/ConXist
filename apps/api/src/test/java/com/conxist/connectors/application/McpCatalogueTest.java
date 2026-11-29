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

    private static McpServer server(URI address, Set<String> allowed) {
        return McpServer.add(UUID.randomUUID(), UUID.randomUUID(), "Server", address, McpAuth.NONE, null,
                List.of(new McpTool("list_files", "List", "Lists", true, Map.of("type", "object"), false)), allowed,
                Instant.parse("2026-11-29T10:00:00Z"));
    }
}
