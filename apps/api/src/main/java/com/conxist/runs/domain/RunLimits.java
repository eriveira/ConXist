package com.conxist.runs.domain;

import com.conxist.platform.RuleViolation;

/**
 * Where every agent run of a workspace stops, whichever comes first: model turns, seconds and tool calls (ADR 0023),
 * and how much its agents may write to the workspace's storage in one run: the largest file and the number of files
 * (ADR 0037). The run loop and the storage tools keep them, not the prompt.
 */
public record RunLimits(int maxSteps, int timeoutSeconds, int maxToolCalls, int maxWriteMegabytes, int maxWrites) {

    /** The largest file an agent may write, in bytes. */
    public long maxWriteBytes() {
        return (long) maxWriteMegabytes * 1024 * 1024;
    }

    /** The largest file Tuga may write in one change, in bytes. */
    public long maxTugaChangeBytes() {
        return Math.min(maxWriteBytes(), MAX_TUGA_CHANGE_BYTES);
    }

    /** What a workspace that never changed its limits uses. */
    public static final RunLimits DEFAULT = new RunLimits(6, 120, 10);
    /** The upload limit (25 MB): an agent never writes a larger file than a person may upload. */
    public static final int MAX_WRITE_MEGABYTES = 25;
    public static final int MAX_WRITES = 100;
    /**
     * The largest file Tuga may write in one change (ADR 0041), whatever the workspace allows agents: the change goes
     * back to ConXist in the person's press, a JSON body ConXist caps at 4 MB before it is read.
     */
    public static final long MAX_TUGA_CHANGE_BYTES = 1024 * 1024;
    public static final int MAX_STEPS = 20;
    public static final int MIN_TIMEOUT_SECONDS = 10;
    public static final int MAX_TIMEOUT_SECONDS = 600;
    public static final int MAX_TOOL_CALLS = 50;

    public RunLimits {
        if (maxSteps < 1 || maxSteps > MAX_STEPS) {
            throw new RuleViolation("run-limits.steps", "Steps must be between 1 and " + MAX_STEPS + ".");
        }
        if (timeoutSeconds < MIN_TIMEOUT_SECONDS || timeoutSeconds > MAX_TIMEOUT_SECONDS) {
            throw new RuleViolation("run-limits.time",
                    "Time must be between " + MIN_TIMEOUT_SECONDS + " and " + MAX_TIMEOUT_SECONDS + " seconds.");
        }
        if (maxToolCalls < 0 || maxToolCalls > MAX_TOOL_CALLS) {
            throw new RuleViolation("run-limits.tool-calls",
                    "Tool calls must be between 0 and " + MAX_TOOL_CALLS + ".");
        }
        if (maxWriteMegabytes < 1 || maxWriteMegabytes > MAX_WRITE_MEGABYTES) {
            throw new RuleViolation("run-limits.write-size",
                    "The largest file must be between 1 and " + MAX_WRITE_MEGABYTES + " MB.");
        }
        if (maxWrites < 0 || maxWrites > MAX_WRITES) {
            throw new RuleViolation("run-limits.writes", "Files per run must be between 0 and " + MAX_WRITES + ".");
        }
    }

    /** Limits with ConXist's default storage writes. */
    public RunLimits(int maxSteps, int timeoutSeconds, int maxToolCalls) {
        this(maxSteps, timeoutSeconds, maxToolCalls, DEFAULT_WRITE_MEGABYTES, DEFAULT_WRITES);
    }

    private static final int DEFAULT_WRITE_MEGABYTES = 1;
    private static final int DEFAULT_WRITES = 20;
}
