package com.conxist.connectors.application;

import java.util.List;
import com.conxist.connectors.domain.McpAuth;

/**
 * What a code host says about the repositories a sign-in may read (ADR 0055): for GitHub, the ones its owner gave
 * ConXist's GitHub App, or the ones a pasted token was given (ADR 0060). The names and descriptions are the host's
 * data, shown as text and never followed.
 */
public interface RepositoryHost {

    /** How the connection signed in, which decides where the host lists its repositories. */
    enum Access {
        /** Through ConXist's own app: the repositories each installation of it was given. */
        APP,
        /** A token the person made on the host and pasted: the repositories the token reads. */
        TOKEN;

        /** How a connection that signs in this way reaches the host. */
        public static Access of(McpAuth auth) {
            return auth == McpAuth.TOKEN ? TOKEN : APP;
        }
    }

    /** At most {@link #MAX_REPOSITORIES}. Throws {@link McpGateway.SignInRefused} when the token is refused. */
    List<Repository> repositories(String bearer, Access access);

    int MAX_REPOSITORIES = 500;

    /**
     * @param fullName      {@code owner/name}
     * @param defaultBranch the branch a person sees first
     */
    record Repository(String fullName, boolean privateRepository, String defaultBranch, String description) {
    }
}
