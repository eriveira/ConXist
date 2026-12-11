package com.conxist.connectors.adapter.web;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import com.conxist.connectors.application.ConnectMcpServer;
import com.conxist.connectors.application.ManageMcpServers;
import com.conxist.connectors.application.McpViews;
import com.conxist.connectors.application.SetConnectionRoles;
import com.conxist.connectors.domain.ConnectionRole;
import com.conxist.connectors.domain.McpServer;
import com.conxist.connectors.domain.McpTool;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Settings › Connections: connect to a server by its address, sign in, tick the tools agents may use (ADR 0017), and
 * give it its roles (ADR 0032).
 */
@RestController
@RequestMapping("/api/mcps")
class McpServersController {

    private static final int MAX_ADDRESS = 2_000;

    private final ConnectMcpServer connect;
    private final ManageMcpServers servers;
    private final SetConnectionRoles roles;

    McpServersController(ConnectMcpServer connect, ManageMcpServers servers, SetConnectionRoles roles) {
        this.connect = connect;
        this.servers = servers;
        this.roles = roles;
    }

    @GetMapping
    List<McpViews.ServerView> list() {
        return servers.list();
    }

    /** The servers ConXist supports, for the Add list (ADR 0030). */
    @GetMapping("/supported")
    McpViews.CatalogueView supported() {
        return servers.catalogue();
    }

    /** Checks the address and finds how to sign in; with a token, checks the token. */
    @PostMapping("/connections")
    ResponseEntity<McpViews.ConnectionView> start(@Valid @RequestBody ConnectionRequest request) {
        return noStore(connect.start(request.address(), request.token(), request.serverId()));
    }

    @GetMapping("/connections/{connectionId}")
    ResponseEntity<McpViews.ConnectionView> connection(@PathVariable UUID connectionId) {
        return noStore(connect.status(connectionId));
    }

    /** The server's sign-in page sends the person here, with a code or an error. */
    @GetMapping("/callback")
    ResponseEntity<String> callback(@RequestParam(required = false) @Size(max = 256) String state,
            @RequestParam(required = false) @Size(max = 4096) String code,
            @RequestParam(required = false) @Size(max = 256) String error) {
        connect.finish(state, code, error);
        return SignInDonePage.response();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    McpViews.ServerView add(@Valid @RequestBody AddRequest request) {
        return servers.add(request.connectionId(), request.name(), Set.copyOf(request.allowedTools()));
    }

    @GetMapping("/{serverId}")
    McpViews.ServerView get(@PathVariable UUID serverId) {
        return servers.get(serverId);
    }

    @PutMapping("/{serverId}")
    McpViews.ServerView update(@PathVariable UUID serverId, @Valid @RequestBody UpdateRequest request) {
        return servers.update(serverId, request.name(), Set.copyOf(request.allowedTools()));
    }

    /** Gives the connection exactly these roles (ADR 0032). */
    @PutMapping("/{serverId}/roles")
    McpViews.ServerView roles(@PathVariable UUID serverId, @Valid @RequestBody RolesRequest request) {
        return roles.set(serverId, Set.copyOf(request.roles()));
    }

    /** Asks the server now: does it answer, and which tools does it list? */
    @PostMapping("/{serverId}/check")
    McpViews.CheckView check(@PathVariable UUID serverId) {
        return servers.check(serverId);
    }

    /** Shows an image as the server's logo: fetched once from its address, or an uploaded file. */
    @PutMapping("/{serverId}/logo")
    McpViews.ServerView useLogo(@PathVariable UUID serverId, @Valid @RequestBody LogoRequest request) {
        return request.image() != null && !request.image().isBlank() ? servers.uploadLogo(serverId, request.image())
                : servers.useLogo(serverId, request.address());
    }

    /** Goes back to the logo ConXist found. */
    @DeleteMapping("/{serverId}/logo")
    McpViews.ServerView dropLogo(@PathVariable UUID serverId) {
        return servers.dropLogo(serverId);
    }

    /** Saves the sign-in a connection for this server got. */
    @PostMapping("/{serverId}/credential")
    McpViews.ServerView signedIn(@PathVariable UUID serverId, @Valid @RequestBody CredentialRequest request) {
        return servers.signedInAgain(serverId, request.connectionId());
    }

    /**
     * Gives the server the Repository role (ADR 0065): it reads the repositories its connection reached on another
     * address of its service, and keeps everything it had.
     */
    @PostMapping("/{serverId}/repository")
    McpViews.ServerView addRepository(@PathVariable UUID serverId, @Valid @RequestBody RepositoryRequest request) {
        return servers.addRepository(serverId, request.connectionId(), Set.copyOf(request.allowedTools()));
    }

    @GetMapping("/{serverId}/uses")
    List<McpViews.AgentUseView> uses(@PathVariable UUID serverId) {
        return servers.uses(serverId);
    }

    @DeleteMapping("/{serverId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove(@PathVariable UUID serverId) {
        servers.remove(serverId);
    }

    record ConnectionRequest(@Size(max = MAX_ADDRESS) String address, @Size(max = ConnectMcpServer.MAX_TOKEN_LENGTH) String token,
            UUID serverId) {
    }

    record AddRequest(@NotNull UUID connectionId, @Size(max = McpServer.MAX_NAME_LENGTH * 2) String name,
            @NotNull @Size(max = McpServer.MAX_TOOLS) List<@NotNull @Pattern(regexp = McpTool.NAME_PATTERN) String> allowedTools) {
    }

    record RepositoryRequest(@NotNull UUID connectionId,
            @NotNull @Size(max = McpServer.MAX_TOOLS) List<@NotNull @Pattern(regexp = McpTool.NAME_PATTERN) String> allowedTools) {
    }

    record RolesRequest(@NotNull @Size(max = 4) List<@NotNull ConnectionRole> roles) {
    }

    record UpdateRequest(@Size(max = McpServer.MAX_NAME_LENGTH * 2) String name,
            @NotNull @Size(max = McpServer.MAX_TOOLS) List<@NotNull @Pattern(regexp = McpTool.NAME_PATTERN) String> allowedTools) {
    }

    /** @param image an uploaded file as a {@code data:image/...} address (ADR 0027); else {@code address} is fetched */
    record LogoRequest(@Size(max = MAX_ADDRESS) String address, @Size(max = 140_000) String image) {
    }

    record CredentialRequest(@NotNull UUID connectionId) {
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.status(HttpStatus.OK).cacheControl(CacheControl.noStore()).body(body);
    }
}
