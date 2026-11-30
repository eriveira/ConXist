package com.conxist.connectors;

import java.util.List;
import java.util.Map;

/**
 * The workspace's own storage as a tool of an agent's run (ADR 0037). Only tools the workspace allows are offered, and
 * every call is checked again against what the workspace allows now and the folders the agent picked: it reads only
 * inside them, writes only inside its write folders, never in a source's folder or ConXist's own. What a file holds is
 * untrusted data.
 */
public interface AgentFiles {

    /** The picked tools the workspace allows, such as {@code read_file}, in the order of {@code picked}. */
    List<Tool> offer(List<String> picked);

    /**
     * Runs one call. A refusal or failure comes back as an error result the model can act on, never an exception.
     *
     * @param tool   such as {@code write_file}
     * @param writes what the run may still write; a write it refuses is not counted
     */
    Result call(String tool, Map<String, Object> arguments, Reach reach, Writes writes);

    /**
     * The storage tools the workspace lets Tuga use (ADR 0040): its read tools over the whole workspace folder but
     * ConXist's own, and, when some folder lets Tuga write (ADR 0041), Write a file and Delete a file. None by default.
     */
    default List<Tool> offerToTuga() {
        return List.of();
    }

    /**
     * Runs one of Tuga's read calls, checked again against what the workspace lets Tuga use now. A tool that changes
     * things is refused here: Tuga only proposes those ({@link #proposeForTuga}).
     */
    default Result callForTuga(String tool, Map<String, Object> arguments) {
        return new Result("This tool is not allowed for Tuga in this workspace.", true, false, Result.NOT_ALLOWED, null);
    }

    /**
     * Checks a write or a delete Tuga wants to make (ADR 0041) without making it: the change comes back to be shown to
     * the person in the chat, who decides. A refusal comes back as an error result and no change.
     *
     * @param writes what this answer may still change; a proposal counts as one change
     */
    default Proposal proposeForTuga(String tool, Map<String, Object> arguments, Writes writes) {
        return new Proposal(new Result("This tool is not allowed for Tuga in this workspace.", true, false,
                Result.NOT_ALLOWED, null), null);
    }

    /**
     * Makes a change Tuga proposed, once the person pressed for it in the chat (ADR 0041). Everything is checked again
     * against what Tuga may use now, as if it were new.
     */
    default Result applyForTuga(Change change, Writes writes) {
        return new Result("This tool is not allowed for Tuga in this workspace.", true, false, Result.NOT_ALLOWED, null);
    }

    /**
     * @param id            such as {@code read_file}
     * @param modelName     the name the model sees, such as {@code storage_read_file}
     * @param changesThings true for writing and deleting
     */
    record Tool(String id, String modelName, String description, Map<String, Object> inputSchema,
            boolean changesThings) {
    }

    /** The folders the agent picked, relative to the workspace's folder, each ending in {@code /}. */
    record Reach(List<String> read, List<String> write) {

        public Reach {
            read = List.copyOf(read);
            write = List.copyOf(write);
        }
    }

    /**
     * @param maxBytes the largest file the run may write
     * @param left     how many more files it may write
     */
    record Writes(long maxBytes, int left) {
    }

    /**
     * A change Tuga proposes in the chat (ADR 0041); nothing is written until the person presses.
     *
     * @param tool     {@code write_file} or {@code delete_file}
     * @param text     the whole text to write; null for a delete
     * @param replaces true when a file is at that path now
     * @param token    ConXist's seal over this change, so only a change Tuga proposed, exactly as shown, can be made
     */
    record Change(String tool, String path, String text, boolean replaces, String token) {
    }

    /** What proposing gave: the result for the model and, when ConXist found nothing against it, the change. */
    record Proposal(Result result, Change change) {
    }

    /**
     * @param text    what the tool answered, or why it refused or failed when {@code error} is true
     * @param wrote   true when it wrote a file, which counts against the run's writes
     * @param refused why ConXist refused the call before it reached the storage, one of the {@code Result} constants,
     *                or null; a failure of the storage itself is an error without one
     * @param detail  for {@link #FILE_TOO_LARGE} the limit in bytes, else null
     */
    record Result(String text, boolean error, boolean wrote, String refused, String detail) {

        public static final String NOT_ALLOWED = "STORAGE_NOT_ALLOWED";
        public static final String OUTSIDE_FOLDERS = "OUTSIDE_FOLDERS";
        public static final String SOURCE_FOLDER = "SOURCE_FOLDER";
        public static final String WRITES_USED = "WRITES_USED";
        public static final String FILE_TOO_LARGE = "FILE_TOO_LARGE";
        /** Tuga's change is not one it proposed as shown, has expired, or the file changed since (ADR 0041). */
        public static final String CHANGE_STALE = "CHANGE_STALE";
    }
}
