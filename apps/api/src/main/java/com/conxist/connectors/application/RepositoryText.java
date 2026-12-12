package com.conxist.connectors.application;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import com.conxist.connectors.LiveRepositories;

/**
 * A pull request or a run of commits as the plain text a flow hands its agents (ADR 0068). Lock files are left out of
 * a diff, since they are long and say little, and the diff is cut at {@link LiveRepositories#MAX_DIFF_CHARACTERS};
 * the text names both, so an agent knows it did not see everything.
 */
final class RepositoryText {

    private static final Set<String> LOCK_FILES = Set.of("package-lock.json", "pnpm-lock.yaml", "yarn.lock",
            "npm-shrinkwrap.json", "bun.lockb", "cargo.lock", "poetry.lock", "pipfile.lock", "uv.lock", "gemfile.lock",
            "composer.lock", "go.sum", "podfile.lock", "pubspec.lock", "mix.lock", "packages.lock.json", "flake.lock");
    private static final String FILE_START = "diff --git ";

    private RepositoryText() {
    }

    static String pull(String repository, RepositoryAnswers.Pull pull, String diff) {
        StringBuilder text = new StringBuilder();
        text.append("Repository: ").append(repository).append('\n');
        text.append("Pull request #").append(pull.number()).append(": ").append(pull.title()).append('\n');
        text.append("State: ").append(pull.state());
        if (!pull.author().isBlank()) {
            text.append(" · Author: ").append(pull.author());
        }
        text.append(" · From ").append(pull.from()).append(" into ").append(pull.into());
        if (!pull.updatedAt().isBlank()) {
            text.append(" · Updated ").append(pull.updatedAt());
        }
        text.append('\n');
        text.append("Changes: ").append(pull.changedFiles()).append(" files, +").append(pull.additions())
                .append(" -").append(pull.deletions()).append('\n');
        text.append("\nDescription:\n").append(pull.body() == null || pull.body().isBlank() ? "(none)" : pull.body().strip())
                .append('\n');
        Diff kept = diff(diff == null ? "" : diff);
        text.append("\nDiff:\n").append(kept.text().isBlank() ? "(none)" : kept.text());
        if (!kept.leftOut().isEmpty()) {
            text.append("\n\nLeft out of the diff (lock files): ").append(String.join(", ", kept.leftOut()));
        }
        if (kept.cut()) {
            text.append("\n\nThe diff was cut at ").append(String.format(Locale.ROOT, "%,d",
                    LiveRepositories.MAX_DIFF_CHARACTERS)).append(" characters.");
        }
        return text.toString();
    }

    static String commits(String repository, List<RepositoryAnswers.Commit> commits) {
        StringBuilder text = new StringBuilder();
        text.append("Repository: ").append(repository).append('\n');
        text.append("The newest ").append(commits.size()).append(commits.size() == 1 ? " commit" : " commits")
                .append(", newest first.\n");
        for (RepositoryAnswers.Commit commit : commits) {
            text.append("\nCommit ").append(shortSha(commit.sha()));
            if (!commit.author().isBlank()) {
                text.append(" · ").append(commit.author());
            }
            if (!commit.date().isBlank()) {
                text.append(" · ").append(commit.date());
            }
            text.append('\n').append(commit.message().strip()).append('\n');
        }
        return text.toString().strip();
    }

    static String shortSha(String sha) {
        return sha.length() > 7 ? sha.substring(0, 7) : sha;
    }

    /** @param leftOut the lock files whose changes were left out */
    record Diff(String text, List<String> leftOut, boolean cut) {
    }

    static Diff diff(String answer) {
        // The toolbox may have cut the host's answer already: what is kept then says so, whichever file the cut fell in.
        boolean cutBefore = answer.endsWith(CallMcpTools.CUT_NOTE);
        String diff = cutBefore ? answer.substring(0, answer.length() - CallMcpTools.CUT_NOTE.length()) : answer;
        List<String> leftOut = new ArrayList<>();
        StringBuilder kept = new StringBuilder();
        for (String file : files(diff)) {
            String path = path(file);
            String name = path.substring(path.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
            if (LOCK_FILES.contains(name)) {
                leftOut.add(path);
            } else {
                kept.append(file);
            }
        }
        boolean over = kept.length() > LiveRepositories.MAX_DIFF_CHARACTERS;
        return new Diff(over ? kept.substring(0, LiveRepositories.MAX_DIFF_CHARACTERS) : kept.toString(),
                List.copyOf(leftOut), over || cutBefore);
    }

    /** The diff split before each file's {@code diff --git} line; what comes before the first is one piece. */
    private static List<String> files(String diff) {
        List<String> files = new ArrayList<>();
        int start = 0;
        int next = diff.startsWith(FILE_START) ? diff.indexOf('\n' + FILE_START) : diff.indexOf(FILE_START);
        while (next >= 0) {
            int at = diff.charAt(next) == '\n' ? next + 1 : next;
            if (at > start) {
                files.add(diff.substring(start, at));
            }
            start = at;
            next = diff.indexOf('\n' + FILE_START, at);
        }
        files.add(diff.substring(start));
        return files;
    }

    /** The file a piece changes, from its {@code diff --git a/path b/path} line; empty for a piece with none. */
    private static String path(String file) {
        if (!file.startsWith(FILE_START)) {
            return "";
        }
        int end = file.indexOf('\n');
        String line = end < 0 ? file : file.substring(0, end);
        int b = line.lastIndexOf(" b/");
        return b < 0 ? "" : line.substring(b + 3).strip();
    }
}
