package com.conxist.connectors.adapter.web;

import java.util.List;
import java.util.UUID;
import com.conxist.connectors.application.BrowseRepositories;
import com.conxist.connectors.application.RepositoryAnswers;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * A repository connection's view in Sources (ADR 0055): code, pull requests and commits read live from the
 * repository's MCP server. The answers are customer data: never cached by the browser, never kept. A repository is
 * named {@code owner/name} in the {@code repo} parameter.
 */
@Validated
@RestController
@RequestMapping("/api/mcps/{serverId}/repo")
class RepositoryViewController {

    private final BrowseRepositories repositories;

    RepositoryViewController(BrowseRepositories repositories) {
        this.repositories = repositories;
    }

    @GetMapping
    ResponseEntity<BrowseRepositories.Repositories> repositories(@PathVariable UUID serverId) {
        return noStore(repositories.repositories(serverId));
    }

    @GetMapping("/branches")
    ResponseEntity<List<String>> branches(@PathVariable UUID serverId, @RequestParam @Size(max = BrowseRepositories.MAX_REPOSITORY) String repo) {
        return noStore(repositories.branches(serverId, repo));
    }

    @GetMapping("/folder")
    ResponseEntity<List<RepositoryAnswers.Entry>> folder(@PathVariable UUID serverId,
            @RequestParam @Size(max = BrowseRepositories.MAX_REPOSITORY) String repo, @RequestParam(required = false) @Size(max = BrowseRepositories.MAX_REF) String ref,
            @RequestParam(defaultValue = "") @Size(max = BrowseRepositories.MAX_PATH) String path) {
        return noStore(repositories.folder(serverId, repo, ref, path));
    }

    /** {@code text} is null for a file that is not text. */
    @GetMapping("/file")
    ResponseEntity<FileView> file(@PathVariable UUID serverId, @RequestParam @Size(max = BrowseRepositories.MAX_REPOSITORY) String repo,
            @RequestParam(required = false) @Size(max = BrowseRepositories.MAX_REF) String ref, @RequestParam @Size(max = BrowseRepositories.MAX_PATH) String path) {
        return noStore(new FileView(path, repositories.file(serverId, repo, ref, path)));
    }

    @GetMapping("/pulls")
    ResponseEntity<List<RepositoryAnswers.PullSummary>> pulls(@PathVariable UUID serverId,
            @RequestParam @Size(max = BrowseRepositories.MAX_REPOSITORY) String repo, @RequestParam(defaultValue = "true") boolean open) {
        return noStore(repositories.pulls(serverId, repo, open));
    }

    @GetMapping("/pulls/{number}")
    ResponseEntity<BrowseRepositories.PullView> pull(@PathVariable UUID serverId, @PathVariable @Min(1) @Max(10_000_000) int number,
            @RequestParam @Size(max = BrowseRepositories.MAX_REPOSITORY) String repo) {
        return noStore(repositories.pull(serverId, repo, number));
    }

    @GetMapping("/commits")
    ResponseEntity<List<RepositoryAnswers.Commit>> commits(@PathVariable UUID serverId,
            @RequestParam @Size(max = BrowseRepositories.MAX_REPOSITORY) String repo, @RequestParam(required = false) @Size(max = BrowseRepositories.MAX_REF) String ref) {
        return noStore(repositories.commits(serverId, repo, ref));
    }

    record FileView(String path, String text) {
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
