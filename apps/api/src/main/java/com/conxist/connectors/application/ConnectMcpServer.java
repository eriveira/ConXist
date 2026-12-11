package com.conxist.connectors.application;

import java.net.URI;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import com.conxist.connectors.application.McpConnections.Connection;
import com.conxist.connectors.application.McpConnections.Status;
import com.conxist.connectors.domain.InvalidMcp;
import com.conxist.connectors.domain.McpAuth;
import com.conxist.connectors.domain.ConnectionRole;
import com.conxist.connectors.domain.McpServer;
import com.conxist.connectors.domain.SupportedServer;
import com.conxist.platform.CurrentWorkspace;
import com.conxist.platform.WorkspaceAccess;
import com.conxist.platform.NotFound;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Connects to an MCP server from its address (ADR 0017). ConXist finds how to sign in itself: it calls the server
 * without a credential, and when the server asks for one it uses the server's own sign-in (OAuth) if it offers one,
 * else it asks for a token, unless the server is one that only signs in (ADR 0061). A pasted token is checked with the server before anything goes on.
 */
public final class ConnectMcpServer {

    private static final Logger log = LoggerFactory.getLogger(ConnectMcpServer.class);
    /** Tokens are long, but not this long; anything longer is not a token. */
    public static final int MAX_TOKEN_LENGTH = 8_000;
    private static final Base64.Encoder URL_SAFE = Base64.getUrlEncoder().withoutPadding();

    private final McpGateway gateway;
    private final McpListing listing;
    private final McpConnections connections;
    private final McpServerRepository servers;
    private final McpServerViews views;
    private final McpCatalogue catalogue;
    private final McpCredentials credentials;
    private final CurrentWorkspace workspace;
    private final WorkspaceAccess access;
    private final SecureRandom random = new SecureRandom();

    public ConnectMcpServer(McpGateway gateway, McpListing listing, McpConnections connections,
            McpServerRepository servers, McpServerViews views, McpCatalogue catalogue, McpCredentials credentials,
            CurrentWorkspace workspace, WorkspaceAccess access) {
        this.gateway = gateway;
        this.listing = listing;
        this.credentials = credentials;
        this.connections = connections;
        this.servers = servers;
        this.views = views;
        this.catalogue = catalogue;
        this.workspace = workspace;
        this.access = access;
    }

    /**
     * Starts a connection to the address, to an added server that signs in again ({@code serverId}), or for an added
     * server that will read the code host at the address, another of its service's ({@code serverId} and
     * {@code address}, ADR 0065).
     *
     * @param token a token the person pasted, or null to let ConXist find how to sign in
     */
    public McpViews.ConnectionView start(String address, String token, UUID serverId) {
        UUID workspaceId = workspace.id();
        boolean through = serverId != null && address != null && !address.isBlank();
        McpServer added = serverId == null ? null : server(workspaceId, serverId);
        URI uri = serverId == null || through ? checked(address) : added.address();
        if (serverId == null && !catalogue.allows(uri)) {
            throw new InvalidMcp("not-supported", "ConXist connects only to the MCP servers in its list for now.");
        }
        if (through && catalogue.repositoryThrough(added.address(), uri).isEmpty()) {
            throw new InvalidMcp("not-same-service", "This connection is for another service.");
        }
        Optional<String> pasted = pastedToken(token);
        Connection started = new Connection(UUID.randomUUID(), workspaceId, serverId, uri, Status.FAILED, null, null,
                null, null, null, null, null, connections.now());
        if (through && pasted.isEmpty()) {
            // A sign-in made for other parts of the service (Jira and Confluence on Atlassian) may reach none of the
            // tools ConXist offers here: then the person signs in again, for this address's scopes.
            Optional<McpGateway.ServerFacts> reused = withItsSignIn(added, uri)
                    .filter(facts -> !facts.tools().isEmpty());
            if (reused.isPresent()) {
                // Ready with no credential of its own: the server keeps the one it has.
                log.info("Workspace {} reached {} with MCP server {}'s sign-in", workspaceId, uri.getHost(), serverId);
                return views.connection(connections.save(started.ready(null, reused.get())));
            }
        }
        if (pasted.isPresent()) {
            if (!catalogue.takesTokens(uri)) {
                throw new InvalidMcp("token-not-taken", "This service signs in on its own page, not with a token.");
            }
            if (!catalogue.takesToken(uri, pasted.get())) {
                // GitHub (ADR 0060): a classic or app token reaches more than the repositories a person picks.
                throw new InvalidMcp("token-kind", "This service takes only the kind of token its steps make.");
            }
            McpGateway.ServerFacts facts = listWithToken(uri, added, pasted.get());
            log.info("Workspace {} connected to an MCP server on {} with a token", workspaceId, uri.getHost());
            return views.connection(connections.save(started.ready(McpCredential.pasted(pasted.get()), facts)));
        }
        try {
            McpGateway.ServerFacts facts = facts(uri, added, null);
            log.info("Workspace {} connected to an MCP server on {} without sign-in", workspaceId, uri.getHost());
            return views.connection(connections.save(started.ready(McpCredential.none(), facts)));
        } catch (McpGateway.SignInRefused asks) {
            boolean reads = added != null && (through || catalogue.plays(added, ConnectionRole.REPOSITORY));
            return signIn(started, reads ? added : null);
        } catch (McpGateway.NotMcp | McpGateway.Unreachable | McpGateway.AddressRefused failure) {
            throw problem(failure);
        }
    }

    /** The connection as it is now; the app asks until the sign-in is done. */
    public McpViews.ConnectionView status(UUID connectionId) {
        return views.connection(connections.find(workspace.id(), connectionId).orElseThrow(ConnectMcpServer::gone));
    }

    /**
     * The server's sign-in page sends the person back here, with a code or an error. Unknown states do nothing, and so
     * does a state that names a workspace the signed-in person isn't in (ADR 0063).
     */
    public void finish(String state, String code, String error) {
        connections.claim(state).ifPresent(connection -> {
            if (!access.mayAct(connection.workspaceId())) {
                log.warn("An MCP sign-in for workspace {} came back to someone outside it", connection.workspaceId());
                connections.save(connection.failed("sign-in-refused"));
                return;
            }
            if (error != null || code == null || code.isEmpty()) {
                log.info("Workspace {} did not finish signing in to an MCP server", connection.workspaceId());
                connections.save(connection.failed("sign-in-refused"));
                return;
            }
            try {
                McpGateway.Tokens tokens = gateway.exchange(connection.signIn(), code, connection.verifier());
                McpServer added = connection.serverId() == null ? null
                        : servers.find(connection.workspaceId(), connection.serverId()).orElse(null);
                McpGateway.ServerFacts facts = facts(connection.address(), added, tokens.accessToken());
                if (added != null && !added.address().equals(connection.address())
                        && !keepsWorking(added, tokens.accessToken())) {
                    // A new sign-in for the code host must keep what the connection reads now (ADR 0065).
                    connections.save(connection.failed("sign-in-loses-tools"));
                    return;
                }
                connections.save(connection.ready(McpCredential.signedIn(connection.signIn(), tokens), facts));
                log.info("Workspace {} signed in to an MCP server on {}", connection.workspaceId(),
                        connection.address().getHost());
            } catch (McpGateway.SignInRefused refused) {
                connections.save(connection.failed("sign-in-refused"));
            } catch (McpGateway.NotMcp notMcp) {
                connections.save(connection.failed("not-mcp"));
            } catch (McpGateway.Unreachable | McpGateway.AddressRefused unreachable) {
                connections.save(connection.failed("unreachable"));
            }
        });
    }

    /**
     * @param reader the added server that reads, or will read, a code host through it (ADR 0065): the sign-in is its own
     *               address's, asking for what its sign-in had and the host's reads, never its writes, so what it reads
     *               now keeps working; null for any other connection
     */
    private McpViews.ConnectionView signIn(Connection started, McpServer reader) {
        Optional<McpGateway.SignIn> signIn;
        try {
            // A connection that reads a code host through it signs in for both, whether it is adding the host or
            // signing in again (ADR 0065).
            Optional<SupportedServer> host = reader == null ? Optional.empty() : catalogue.through(reader.address());
            signIn = host.isPresent() ? gateway.signInFor(reader.address()).map(found -> widened(reader, found,
                            host.get()))
                    : gateway.signInFor(started.address()).map(found -> catalogue.narrowed(started.address(), found));
        } catch (McpGateway.Unreachable | McpGateway.AddressRefused | McpGateway.SignInRefused | McpGateway.NotMcp none) {
            signIn = Optional.empty();
        }
        if (signIn.isEmpty() && !catalogue.takesTokens(started.address())) {
            // A server that only signs in (ADR 0061): its sign-in is not answering now; a token is never the way round.
            log.warn("MCP server on {} offers no sign-in ConXist can use now", started.address().getHost());
            throw new InvalidMcp("sign-in-unavailable", "Its sign-in page isn't answering. Try again in a moment.");
        }
        if (signIn.isEmpty()) {
            return views.connection(connections.save(new Connection(started.id(), started.workspaceId(),
                    started.serverId(), started.address(), Status.TOKEN_NEEDED, null, null, null, null, null, null,
                    null, started.startedAt())));
        }
        String state = secret();
        String verifier = secret();
        URI url = gateway.authorizationUrl(signIn.get(), state, verifier);
        return views.connection(connections.save(new Connection(started.id(), started.workspaceId(),
                started.serverId(), started.address(), Status.SIGNING_IN, signIn.get(), state, verifier, url, null,
                null, null, started.startedAt())));
    }

    /**
     * What the address lists with the sign-in the added server already has, refreshed if it must be; empty when it
     * has none the address takes, or the service refuses it there, so the person signs in. A token is reused only where
     * a token of its kind is taken (ADR 0060, ADR 0061).
     */
    private Optional<McpGateway.ServerFacts> withItsSignIn(McpServer server, URI uri) {
        if (server.auth() == McpAuth.NONE) {
            return Optional.empty();
        }
        try {
            String used = credentials.bearer(server);
            if (server.auth() == McpAuth.TOKEN && !catalogue.takesToken(uri, used)) {
                return Optional.empty();
            }
            try {
                return Optional.of(listing.at(uri, used));
            } catch (McpGateway.SignInRefused refused) {
                if (server.auth() != McpAuth.OAUTH) {
                    return Optional.empty();
                }
                return Optional.of(listing.at(uri, credentials.refreshed(server, used)));
            }
        } catch (McpGateway.SignInRefused | McpGateway.NotMcp | McpGateway.Unreachable
                | McpGateway.AddressRefused failed) {
            return Optional.empty();
        }
    }

    /**
     * The scopes the reader's sign-in had (else what its sign-in lists), at the reader's own address, with the code
     * host's reads and never its writes: one sign-in for both (ADR 0065).
     */
    private McpGateway.SignIn widened(McpServer reader, McpGateway.SignIn found, SupportedServer host) {
        String had = servers.credential(reader.workspaceId(), reader.id()).map(McpCredential::signIn)
                .map(McpGateway.SignIn::scope).orElse(found.scope());
        return new McpGateway.SignIn(found.issuer(), found.authorizationEndpoint(), found.tokenEndpoint(),
                found.clientId(), found.resource(), host.scopeWith(had, found.scope()));
    }

    /** Whether the reader's own address still answers with this token. */
    private boolean keepsWorking(McpServer reader, String token) {
        try {
            listing.at(reader.address(), token);
            return true;
        } catch (McpGateway.SignInRefused | McpGateway.NotMcp | McpGateway.Unreachable
                | McpGateway.AddressRefused failed) {
            log.info("Workspace {}: a new sign-in no longer reaches MCP server {}", reader.workspaceId(), reader.id());
            return false;
        }
    }

    /**
     * What the address lists with this token: an added server signing in again lists what it reads, the code host it
     * reads through included (ADR 0065); any other connection, what the address offers.
     */
    private McpGateway.ServerFacts facts(URI uri, McpServer added, String token) {
        return added != null && added.address().equals(uri) ? listing.of(added, token) : listing.at(uri, token);
    }

    private McpGateway.ServerFacts listWithToken(URI uri, McpServer added, String token) {
        try {
            return facts(uri, added, token);
        } catch (McpGateway.SignInRefused refused) {
            throw new InvalidMcp("token-refused",
                    "The server refused this token. Check that it is active and copied in full.");
        } catch (McpGateway.NotMcp | McpGateway.Unreachable | McpGateway.AddressRefused failure) {
            throw problem(failure);
        }
    }

    private URI checked(String address) {
        try {
            return gateway.checked(address == null ? "" : address.strip());
        } catch (McpGateway.Unreachable unknownHost) {
            throw problem(unknownHost);
        } catch (McpGateway.AddressRefused refused) {
            throw refusedAddress(refused);
        }
    }

    private static InvalidMcp refusedAddress(McpGateway.AddressRefused refused) {
        return switch (refused.code()) {
            case "address-not-https" -> new InvalidMcp("address-not-https", "Use an address that starts with https://.");
            case "address-private" -> new InvalidMcp("address-private",
                    "This address is on a private network. ConXist only connects to servers on the internet.");
            default -> new InvalidMcp("address-invalid", "This does not look like a server address.");
        };
    }

    private McpServer server(UUID workspaceId, UUID serverId) {
        return servers.find(workspaceId, serverId)
                .orElseThrow(() -> new NotFound("mcp.not-found", "This MCP server is no longer in this workspace."));
    }

    private static Optional<String> pastedToken(String token) {
        String value = token == null ? "" : token.strip();
        if (value.isEmpty()) {
            return Optional.empty();
        }
        if (value.length() > MAX_TOKEN_LENGTH || value.chars().anyMatch(c -> c <= ' ' || c == 127)) {
            throw new InvalidMcp("token-invalid", "This does not look like a token. Copy it again.");
        }
        return Optional.of(value);
    }

    static RuntimeException problem(RuntimeException failure) {
        if (failure instanceof McpGateway.AddressRefused refused) {
            return refusedAddress(refused);
        }
        if (failure instanceof McpGateway.NotMcp) {
            return new InvalidMcp("not-mcp", "This address answered, but not as an MCP server. Check the address.");
        }
        return new InvalidMcp("unreachable", "ConXist could not reach this server. Check the address and try again.");
    }

    private String secret() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return URL_SAFE.encodeToString(bytes);
    }

    private static NotFound gone() {
        return new NotFound("mcp.connection-gone", "This connection expired. Start again.");
    }
}
