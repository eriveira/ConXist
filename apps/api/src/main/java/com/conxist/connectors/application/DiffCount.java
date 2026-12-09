package com.conxist.connectors.application;

/**
 * A pull request's size from its diff (ADR 0057), for a host that doesn't say it, such as Bitbucket: lines added and
 * removed, and files changed.
 */
final class DiffCount {

    private DiffCount() {
    }

    /** The pull request as it is when the host gave its size or the diff is empty; else with the diff's count. */
    static RepositoryAnswers.Pull fill(RepositoryAnswers.Pull pull, String diff) {
        boolean sized = pull.additions() + pull.deletions() + pull.changedFiles() > 0;
        if (sized || diff == null || diff.isBlank()) {
            return pull;
        }
        int added = 0;
        int removed = 0;
        int files = 0;
        for (String line : (Iterable<String>) diff.lines()::iterator) {
            if (line.startsWith("diff --git ")) {
                files++;
            } else if (line.startsWith("+") && !line.startsWith("+++ ")) {
                added++;
            } else if (line.startsWith("-") && !line.startsWith("--- ")) {
                removed++;
            }
        }
        return new RepositoryAnswers.Pull(pull.number(), pull.title(), pull.state(), pull.author(), pull.into(),
                pull.from(), pull.body(), added, removed, files, pull.updatedAt());
    }
}
