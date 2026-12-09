package com.conxist.connectors.adapter.github;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import com.conxist.connectors.adapter.mcp.BoundedBody;
import com.conxist.connectors.application.McpGateway;
import com.conxist.connectors.application.RepositoryHost;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The repositories a GitHub connection reads, from GitHub's REST API with the connection's own token: through
 * ConXist's GitHub App (ADR 0055), every installation of the app the person can see and its repositories; with a
 * pasted fine-grained token (ADR 0060), the repositories the token was given. Only GitHub's API address is called, and
 * never through a redirect.
 */
public final class HttpGitHubRepositories implements RepositoryHost {

    private static final int PER_PAGE = 100;
    private static final int MAX_INSTALLATIONS = 20;
    /** Pages per installation: enough for {@link #MAX_REPOSITORIES}, and an end however the host answers. */
    private static final int MAX_PAGES = MAX_REPOSITORIES / PER_PAGE;
    private static final int MAX_ANSWER_BYTES = 2 * 1024 * 1024;

    private final RestClient http;
    private final URI api;
    private final JsonMapper json = JsonMapper.builder().build();

    /** @param http must not follow redirects, so the token is never sent to another host */
    public HttpGitHubRepositories(RestClient http, URI api) {
        this.http = http;
        this.api = api;
    }

    @Override
    public List<Repository> repositories(String bearer, Access access) {
        return access == Access.TOKEN ? ofToken(bearer) : ofApp(bearer);
    }

    /** {@code /user/repos} answers, for a fine-grained token, only the repositories it was given. */
    private List<Repository> ofToken(String bearer) {
        List<Repository> repositories = new ArrayList<>();
        for (int page = 1; page <= MAX_PAGES && repositories.size() < MAX_REPOSITORIES; page++) {
            JsonNode listed = get(bearer, "/user/repos", page);
            addAll(repositories, listed);
            if (listed.size() < PER_PAGE) {
                break;
            }
        }
        return repositories;
    }

    private List<Repository> ofApp(String bearer) {
        List<Repository> repositories = new ArrayList<>();
        JsonNode installations = get(bearer, "/user/installations", 1).path("installations");
        int seen = 0;
        for (JsonNode installation : installations) {
            long id = installation.path("id").asLong(0);
            if (id <= 0 || ++seen > MAX_INSTALLATIONS) {
                continue;
            }
            for (int page = 1; page <= MAX_PAGES && repositories.size() < MAX_REPOSITORIES; page++) {
                JsonNode listed = get(bearer, "/user/installations/" + id + "/repositories", page)
                        .path("repositories");
                addAll(repositories, listed);
                if (listed.size() < PER_PAGE) {
                    break;
                }
            }
        }
        return repositories;
    }

    private static void addAll(List<Repository> repositories, JsonNode listed) {
        for (JsonNode repository : listed) {
            String name = repository.path("full_name").asString("");
            if (!name.isEmpty() && repositories.size() < MAX_REPOSITORIES) {
                repositories.add(new Repository(name, repository.path("private").asBoolean(true),
                        repository.path("default_branch").asString("main"),
                        repository.path("description").asString("")));
            }
        }
    }

    private JsonNode get(String bearer, String path, int page) {
        URI uri = UriComponentsBuilder.fromUri(api).path(path).queryParam("per_page", PER_PAGE)
                .queryParam("page", page).build().toUri();
        try {
            return http.get().uri(uri).accept(MediaType.parseMediaType("application/vnd.github+json"))
                    .header("Authorization", "Bearer " + bearer).header("X-GitHub-Api-Version", "2022-11-28")
                    .exchange((sent, answer) -> {
                        int status = answer.getStatusCode().value();
                        byte[] body = BoundedBody.read(answer.getBody(), MAX_ANSWER_BYTES);
                        if (status == 401) {
                            throw new McpGateway.SignInRefused("GitHub refused the sign-in");
                        }
                        if (status >= 300) {
                            throw new McpGateway.Unreachable("GitHub " + status);
                        }
                        return json.readTree(body);
                    });
        } catch (McpGateway.SignInRefused | McpGateway.Unreachable known) {
            throw known;
        } catch (RuntimeException failed) {
            throw new McpGateway.Unreachable(failed.getClass().getSimpleName());
        }
    }
}
