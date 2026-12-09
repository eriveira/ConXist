package com.conxist.connectors.application;

import java.util.List;

/**
 * What a code host says about the repositories a sign-in may read (ADR 0055): for GitHub, the ones its owner gave
 * ConXist's GitHub App. The names and descriptions are the host's data, shown as text and never followed.
 */
public interface RepositoryHost {

    /** At most {@link #MAX_REPOSITORIES}. Throws {@link McpGateway.SignInRefused} when the token is refused. */
    List<Repository> repositories(String bearer);

    int MAX_REPOSITORIES = 500;

    /**
     * @param fullName      {@code owner/name}
     * @param defaultBranch the branch a person sees first
     */
    record Repository(String fullName, boolean privateRepository, String defaultBranch, String description) {
    }
}
