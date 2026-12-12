package com.conxist.connectors.config;

import java.net.http.HttpClient;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import com.conxist.agents.AgentBriefs;
import com.conxist.agents.AgentMcpTools;
import com.conxist.connectors.McpToolbox;
import com.conxist.connectors.adapter.api.HttpApiGateway;
import com.conxist.connectors.adapter.mcp.HttpMcpGateway;
import com.conxist.connectors.adapter.mcp.PresetSignIn;
import com.conxist.connectors.adapter.openapi.OpenApiReader;
import com.conxist.connectors.adapter.plaud.JacksonPlaudAnswers;
import com.conxist.connectors.adapter.storage.LocalObjectStore;
import com.conxist.connectors.adapter.storage.NioComputerDisk;
import com.conxist.connectors.adapter.storage.R2ObjectStore;
import com.conxist.connectors.application.AllowedMcpTools;
import com.conxist.connectors.application.ApiDescriptions;
import com.conxist.connectors.application.ApiGateway;
import com.conxist.connectors.PlaudAccess;
import com.conxist.connectors.application.BrowsePlaud;
import com.conxist.connectors.application.CallMcpTools;
import com.conxist.connectors.application.ConnectMcpServer;
import com.conxist.connectors.application.IntegrationRepository;
import com.conxist.connectors.application.IntegrationViews;
import com.conxist.connectors.application.ManageIntegrations;
import com.conxist.connectors.application.ManageMcpServers;
import com.conxist.connectors.StoredFileLabels;
import com.conxist.connectors.application.BrowseStorage;
import com.conxist.connectors.application.SaveForFlows;
import com.conxist.connectors.application.ComputerFolders;
import com.conxist.connectors.application.ManageStorage;
import com.conxist.connectors.application.AgentStorageRepository;
import com.conxist.connectors.application.AllowedAgentStorage;
import com.conxist.connectors.application.ManageAgentStorage;
import com.conxist.connectors.application.StorageForAgents;
import com.conxist.connectors.application.McpCatalogue;
import com.conxist.connectors.application.McpConnections;
import com.conxist.connectors.application.KeepThroughPlaud;
import com.conxist.connectors.application.McpCredentials;
import com.conxist.connectors.application.McpGateway;
import com.conxist.connectors.application.McpListing;
import com.conxist.connectors.application.McpServerRepository;
import com.conxist.connectors.application.McpServerViews;
import com.conxist.connectors.application.ObjectStore;
import com.conxist.connectors.application.StoragePlaces;
import com.conxist.connectors.application.SetConnectionRoles;
import com.conxist.connectors.application.StorageRepository;
import com.conxist.connectors.domain.SupportedServer;
import com.conxist.connectors.adapter.github.HttpGitHubRepositories;
import com.conxist.connectors.adapter.github.GitHubRepositoryTools;
import com.conxist.connectors.adapter.bitbucket.BitbucketRepositoryTools;
import com.conxist.connectors.application.BrowseRepositories;
import com.conxist.connectors.application.RepositoryTools;
import com.conxist.platform.CurrentWorkspace;
import com.conxist.platform.WorkspaceAccess;
import com.conxist.platform.SecretBox;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Wires MCP servers and custom APIs (ADR 0027): the HTTP gateways, the connections being made, and the use cases. */
@Configuration(proxyBeanMethods = false)
class ConnectorsConfiguration {

    /** Timeouts, and no redirects, so a token is never sent to another host. */
    @Bean
    McpGateway mcpGateway(ConnectorsProperties properties, Clock clock) {
        ConnectorsProperties.GitHub github = properties.github();
        List<PresetSignIn> presets = github.configured()
                ? List.of(new PresetSignIn(github.address(), github.authorizationEndpoint(), github.tokenEndpoint(),
                        github.clientId(), github.clientSecret()))
                : List.of();
        return new HttpMcpGateway(noRedirects(properties), properties.allowLoopback(), properties.faviconService(),
                properties.redirectUri(), clock, presets);
    }

    /** Timeouts, and no redirects, so a token is never sent to another host. */
    private static RestClient noRedirects(ConnectorsProperties properties) {
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(properties.connectTimeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .build());
        requests.setReadTimeout(properties.readTimeout());
        return RestClient.builder().requestFactory(requests).build();
    }

    /** Custom APIs (ADR 0027): timeouts and no redirects, so a secret never reaches another host. */
    @Bean
    ApiGateway apiGateway(ConnectorsProperties properties, McpGateway icons, Clock clock) {
        HttpClient http = HttpClient.newBuilder()
                .connectTimeout(properties.connectTimeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        return new HttpApiGateway(http, properties.allowLoopback(), icons, properties.readTimeout(), clock);
    }

    @Bean
    ApiDescriptions apiDescriptions() {
        return new OpenApiReader();
    }

    @Bean
    IntegrationViews integrationViews(McpServerViews views) {
        return new IntegrationViews(views);
    }

    @Bean
    ManageIntegrations manageIntegrations(IntegrationRepository integrations, ApiGateway gateway,
            ApiDescriptions descriptions, IntegrationViews views, CurrentWorkspace workspace, Clock clock,
            ConnectorsProperties properties) {
        return new ManageIntegrations(integrations, gateway, descriptions, views, workspace, clock,
                properties.ownServers());
    }

    /** The servers a person adds from the list, each with its own view in Sources (ADR 0030). */
    @Bean
    McpCatalogue mcpCatalogue(ConnectorsProperties properties) {
        List<SupportedServer> supported = new ArrayList<>();
        supported.add(new SupportedServer(BrowsePlaud.VIEW, "Plaud", SupportedServer.Group.SOURCES,
                properties.plaudAddress()));
        // Always offered (ADR 0060): through ConXist's own app when it is set, else with a token the person pastes.
        RepositoryTools github = new GitHubRepositoryTools();
        supported.add(new SupportedServer(github.id(), "GitHub", SupportedServer.Group.REPOSITORIES,
                properties.github().address(), github.offered(), Set.of(), GitHubRepositoryTools.TOKEN_PREFIX));
        RepositoryTools bitbucket = new BitbucketRepositoryTools();
        supported.add(new SupportedServer(bitbucket.id(), "Bitbucket", SupportedServer.Group.REPOSITORIES,
                properties.bitbucketAddress(), bitbucket.offered(), BitbucketRepositoryTools.READ_SCOPES));
        return new McpCatalogue(supported, properties.ownServers());
    }

    @Bean
    BrowsePlaud browsePlaud(McpServerRepository servers, McpCatalogue catalogue, CallMcpTools toolbox,
            CurrentWorkspace workspace) {
        return new BrowsePlaud(servers, catalogue, toolbox, new JacksonPlaudAnswers(), workspace);
    }

    /**
     * A repository connection's view in Sources: GitHub through ConXist's own GitHub App (ADR 0055) or a pasted token
     * (ADR 0060), Bitbucket (ADR 0057).
     */
    @Bean
    BrowseRepositories browseRepositories(McpServerRepository servers, McpCatalogue catalogue, CallMcpTools toolbox,
            McpCredentials credentials, CurrentWorkspace workspace, ConnectorsProperties properties, Clock clock) {
        ConnectorsProperties.GitHub github = properties.github();
        // A token's repositories are changed on GitHub's token page; the app's, where it is installed. Bitbucket reads
        // every repository the person may, so it has no such place.
        Map<String, BrowseRepositories.ChooseAt> choose = Map.of(GitHubRepositoryTools.ID,
                new BrowseRepositories.ChooseAt(github.configured() ? github.chooseRepositories().toString() : "",
                        github.tokens().toString()));
        return new BrowseRepositories(servers, catalogue, toolbox, credentials,
                new HttpGitHubRepositories(noRedirects(properties), github.api()),
                List.of(new GitHubRepositoryTools(), new BitbucketRepositoryTools()), choose, workspace, clock);
    }

    @Bean
    McpConnections mcpConnections(Clock clock) {
        return new McpConnections(clock);
    }

    @Bean
    McpCredentials mcpCredentials(McpServerRepository servers, McpGateway gateway, Clock clock) {
        return new McpCredentials(servers, gateway, clock);
    }

    @Bean
    McpServerViews mcpServerViews(AgentBriefs agents, McpCatalogue catalogue) {
        return new McpServerViews(agents, catalogue);
    }

    @Bean
    McpListing mcpListing(McpGateway gateway, McpCatalogue catalogue) {
        return new McpListing(gateway, catalogue);
    }

    @Bean
    ConnectMcpServer connectMcpServer(McpGateway gateway, McpListing listing, McpConnections connections,
            McpServerRepository servers, McpServerViews views, McpCatalogue catalogue, McpCredentials credentials,
            CurrentWorkspace workspace, WorkspaceAccess access) {
        return new ConnectMcpServer(gateway, listing, connections, servers, views, catalogue, credentials, workspace,
                access);
    }

    @Bean
    ManageMcpServers manageMcpServers(McpServerRepository servers, McpConnections connections,
            McpCredentials credentials, McpGateway gateway, McpListing listing, McpServerViews views,
            McpCatalogue catalogue, CurrentWorkspace workspace, Clock clock) {
        return new ManageMcpServers(servers, connections, credentials, gateway, listing, views, catalogue, workspace,
                clock);
    }

    @Bean
    SetConnectionRoles setConnectionRoles(McpServerRepository servers, McpServerViews views, McpCatalogue catalogue,
            CurrentWorkspace workspace) {
        return new SetConnectionRoles(servers, views, catalogue, workspace);
    }

    /** Answers the agents module whether a tool is still allowed. */
    @Bean
    AgentMcpTools agentMcpTools(McpServerRepository servers, IntegrationRepository integrations,
            McpCatalogue catalogue, CurrentWorkspace workspace) {
        return new AllowedMcpTools(servers, integrations, catalogue, workspace);
    }

    /** What runs offer and call. */
    @Bean
    CallMcpTools mcpToolbox(McpServerRepository servers, McpCredentials credentials, McpGateway gateway,
            IntegrationRepository integrations, ApiGateway apis, McpCatalogue catalogue, CurrentWorkspace workspace,
            Clock clock) {
        return new CallMcpTools(servers, credentials, gateway, integrations, apis, catalogue, workspace, clock);
    }

    /** What a meeting recorder keeps Plaud meetings through, with the connection's own sign-in (ADR 0034). */
    @Bean
    PlaudAccess plaudAccess(McpServerRepository servers, McpCatalogue catalogue, McpCredentials credentials,
            McpGateway gateway, Clock clock) {
        return new KeepThroughPlaud(servers, catalogue, credentials, gateway, clock);
    }

    /** Cloudflare R2, where a workspace may keep its files (ADR 0033). */
    @Bean
    ObjectStore objectStore(ConnectorsProperties properties, Clock clock) {
        return new R2ObjectStore(properties.r2Endpoint(), properties.connectTimeout(), properties.readTimeout(), clock);
    }

    /** Settings › Connections' storage, and where other modules keep files ({@code WorkspaceStorage}). */
    @Bean
    ManageStorage manageStorage(StorageRepository connections, ObjectStore objects, CurrentWorkspace workspace,
            Clock clock, AgentBriefs agents, StoragePlaces places) {
        return new ManageStorage(connections, objects, workspace, clock, agents, places);
    }

    /**
     * Where a workspace's files are: its bucket, else ConXist's own storage (ADR 0039), in the folder Capture has always
     * kept uploads in, sealed the same way.
     */
    @Bean
    StoragePlaces storagePlaces(StorageRepository connections, ObjectStore objects, SecretBox box,
            @Value("${conxist.capture.storage-root}") Path storageRoot) {
        return new StoragePlaces(connections, objects, new LocalObjectStore(storageRoot, box));
    }

    /** What the workspace lets agents do in its storage now; answers the agents module too (ADR 0037). */
    @Bean
    AllowedAgentStorage allowedAgentStorage(AgentStorageRepository settings, StorageRepository connections,
            StoredFileLabels labels, CurrentWorkspace workspace) {
        return new AllowedAgentStorage(settings, connections, labels, workspace);
    }

    /** Settings › Connections › storage: the tools and folders agents may use (ADR 0037). */
    @Bean
    ManageAgentStorage manageAgentStorage(AgentStorageRepository settings, AllowedAgentStorage allowed,
            StorageRepository connections, StoredFileLabels labels, AgentBriefs agents, CurrentWorkspace workspace,
            Clock clock) {
        return new ManageAgentStorage(settings, allowed, connections, labels, agents, workspace, clock);
    }

    /** The storage as a tool of agents' runs (ADR 0037). */
    @Bean
    StorageForAgents agentFiles(AllowedAgentStorage allowed, AgentStorageRepository settings,
            StorageRepository connections, BrowseStorage storage, CurrentWorkspace workspace, SecretBox box,
            Clock clock) {
        return new StorageForAgents(allowed, settings, connections, storage, workspace, box, clock);
    }

    /** The storage explorer in Sources (ADR 0036); uploads it keeps as they are have the same limit as Capture's. */
    @Bean
    BrowseStorage browseStorage(StoragePlaces places, StoredFileLabels labels, CurrentWorkspace workspace,
            @Value("${conxist.capture.max-file-bytes}") long maxFileBytes) {
        return new BrowseStorage(places, labels, workspace, maxFileBytes);
    }

    /** Where a flow's Save box writes (ADR 0054). */
    @Bean
    SaveForFlows saveForFlows(BrowseStorage storage, AllowedAgentStorage allowed, CurrentWorkspace workspace,
            ComputerFolders computer) {
        return new SaveForFlows(storage, allowed, workspace, computer);
    }

    /**
     * The folders of this computer a flow may save in (ADR 0067): {@code conxist.computer.folders}, comma-separated,
     * the home folder unless set; blank offers none.
     */
    @Bean
    ComputerFolders computerFolders(@Value("${conxist.computer.folders:}") List<String> folders) {
        return new ComputerFolders(new NioComputerDisk(), folders, System.getProperty("user.home"));
    }
}
