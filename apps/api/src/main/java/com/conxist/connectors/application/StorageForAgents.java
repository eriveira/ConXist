package com.conxist.connectors.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import com.conxist.connectors.AgentFiles;
import com.conxist.connectors.domain.AgentFolder;
import com.conxist.connectors.domain.StoragePath;
import com.conxist.connectors.domain.StorageReach;
import com.conxist.connectors.domain.StorageTool;
import com.conxist.platform.CurrentWorkspace;
import com.conxist.platform.NotFound;
import com.conxist.platform.RuleViolation;
import com.conxist.platform.SecretBox;

/**
 * The workspace's own storage as an agent's tool (ADR 0037), through the same calls as the storage explorer. Each call
 * reads what the workspace allows now: a tool it no longer allows, or a folder outside the agent's reach, is refused
 * with words the model can act on, and nothing is read or written.
 */
public final class StorageForAgents implements AgentFiles {

    static final String PREFIX = "storage_";
    /** How long a person has to press for a change Tuga proposed. */
    static final Duration PROPOSAL_LIFE = Duration.ofHours(2);
    private static final byte[] SEAL_CONTEXT = "conxist:tuga-change:v1".getBytes(StandardCharsets.UTF_8);
    /** The workspace's own folder as a whole: every path inside it. */
    private static final String WHOLE = "";

    private final AllowedAgentStorage settings;
    private final AgentStorageRepository folders;
    private final StorageRepository connections;
    private final BrowseStorage storage;
    private final CurrentWorkspace workspace;
    private final SecretBox box;
    private final Clock clock;

    /**
     * @param box   seals each change Tuga proposes, so the press can make only that change, as shown (ADR 0041)
     */
    public StorageForAgents(AllowedAgentStorage settings, AgentStorageRepository folders, StorageRepository connections,
            BrowseStorage storage, CurrentWorkspace workspace, SecretBox box, Clock clock) {
        this.settings = settings;
        this.folders = folders;
        this.connections = connections;
        this.storage = storage;
        this.workspace = workspace;
        this.box = box;
        this.clock = clock;
    }

    @Override
    public List<Tool> offer(List<String> picked) {
        UUID workspaceId = workspace.id();
        if (picked.isEmpty() || connections.find(workspaceId).isEmpty()) {
            return List.of();
        }
        List<StorageTool> allowed = settings.allowedTools(workspaceId);
        return picked.stream().distinct().map(StorageTool::of).flatMap(Optional::stream).filter(allowed::contains)
                .map(StorageForAgents::tool).toList();
    }

    @Override
    public Result call(String id, Map<String, Object> arguments, Reach reach, Writes writes) {
        UUID workspaceId = workspace.id();
        Optional<StorageTool> tool = StorageTool.of(id);
        if (tool.isEmpty() || connections.find(workspaceId).isEmpty()
                || !settings.allowedTools(workspaceId).contains(tool.get())) {
            return refused(Result.NOT_ALLOWED, "This tool is no longer allowed in this workspace.");
        }
        return run(workspaceId, tool.get(), arguments, reach, writes);
    }

    /**
     * Tuga's read tools the workspace switched on, and its write tools only while some folder lets Tuga write
     * (ADR 0041).
     */
    @Override
    public List<Tool> offerToTuga() {
        UUID workspaceId = workspace.id();
        if (connections.find(workspaceId).isEmpty()) {
            return List.of();
        }
        boolean mayWrite = !tugaReach(workspaceId).write().isEmpty();
        return folders.tugaTools(workspaceId).stream().filter(tool -> mayWrite || !tool.changesThings())
                .map(StorageForAgents::tugaTool).toList();
    }

    /**
     * Tuga reads the whole of the workspace's own folder, as the person in the chat sees it in Sources › In your
     * storage, except ConXist's own. It never writes from here.
     */
    @Override
    public Result callForTuga(String id, Map<String, Object> arguments) {
        UUID workspaceId = workspace.id();
        Optional<StorageTool> tool = tugaMay(workspaceId, id);
        if (tool.isEmpty() || tool.get().changesThings()) {
            return refused(Result.NOT_ALLOWED, "This tool is not allowed for Tuga in this workspace.");
        }
        return run(tool.get(), arguments, tugaReach(workspaceId), new Writes(0, 0), workspaceId, false);
    }

    /** Checks Tuga's write or delete as if it were made, and hands it back to be shown to the person (ADR 0041). */
    @Override
    public Proposal proposeForTuga(String id, Map<String, Object> arguments, Writes writes) {
        UUID workspaceId = workspace.id();
        Optional<StorageTool> tool = tugaMay(workspaceId, id);
        if (tool.isEmpty() || !tool.get().changesThings()) {
            return new Proposal(refused(Result.NOT_ALLOWED, "This tool is not allowed for Tuga in this workspace."),
                    null);
        }
        Map<String, Object> input = arguments == null ? Map.of() : arguments;
        try {
            String path = StoragePath.file(required(text(input, "path"), "path"));
            String content = tool.get() == StorageTool.WRITE_FILE ? required(text(input, "text"), "text") : null;
            Optional<Result> problem = check(workspaceId, tugaReach(workspaceId), new Asked(tool.get(), path, content, true),
                    writes);
            if (problem.isPresent()) {
                return new Proposal(problem.get(), null);
            }
            boolean there = storage.has(path);
            if (tool.get() == StorageTool.DELETE_FILE && !there) {
                return new Proposal(failed("There is no file " + path + ". Nothing was proposed."), null);
            }
            String verb = tool.get() == StorageTool.DELETE_FILE ? "Deleting " : there ? "Replacing " : "Writing ";
            return new Proposal(answer(verb + path + " is shown to the person as a proposal. Nothing changes until"
                    + " they press for it in the chat; do not say it is done."),
                    new Change(tool.get().id(), path, content, there, seal(workspaceId, tool.get(), path, content, there)));
        } catch (RuleViolation problem) {
            return new Proposal(failed(problem.getMessage()), null);
        }
    }

    /** The person pressed for Tuga's change: checked again against what Tuga may use now, then made (ADR 0041). */
    @Override
    public Result applyForTuga(Change change, Writes writes) {
        UUID workspaceId = workspace.id();
        Optional<StorageTool> tool = tugaMay(workspaceId, change.tool());
        if (tool.isEmpty() || !tool.get().changesThings()) {
            return refused(Result.NOT_ALLOWED, "Tuga may no longer change files in this workspace.");
        }
        if (!sealed(change, workspaceId, tool.get())) {
            return refused(Result.CHANGE_STALE, "This is not a change Tuga proposed, or it is too old. Ask Tuga again.");
        }
        try {
            if (storage.has(StoragePath.file(change.path())) != change.replaces()) {
                return refused(Result.CHANGE_STALE, "The file changed since Tuga proposed this. Ask Tuga again.");
            }
        } catch (RuleViolation problem) {
            return failed(problem.getMessage());
        }
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("path", change.path());
        if (change.text() != null) {
            input.put("text", change.text());
        }
        try {
            return run(tool.get(), input, tugaReach(workspaceId), writes, workspaceId, true);
        } catch (NotFound gone) {
            return refused(Result.CHANGE_STALE, "The file is gone since Tuga proposed this. Ask Tuga again.");
        }
    }

    /**
     * ConXist's seal over a change: the workspace, the tool, the path, a hash of the text, whether it replaces a file,
     * and until when it may be made. Only ConXist can make one, so the press makes exactly what the card showed.
     */
    private String seal(UUID workspaceId, StorageTool tool, String path, String text, boolean replaces) {
        String fields = String.join("\n", workspaceId.toString(), tool.id(), path, hash(text), String.valueOf(replaces),
                String.valueOf(clock.instant().plus(PROPOSAL_LIFE).getEpochSecond()));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(box.seal(fields.getBytes(StandardCharsets.UTF_8),
                SEAL_CONTEXT));
    }

    private boolean sealed(Change change, UUID workspaceId, StorageTool tool) {
        if (change.token() == null || change.token().length() > 2_000) {
            return false;
        }
        String[] fields;
        try {
            fields = new String(box.open(Base64.getUrlDecoder().decode(change.token()), SEAL_CONTEXT),
                    StandardCharsets.UTF_8).split("\n", -1);
        } catch (RuntimeException notOurs) {
            return false;
        }
        return fields.length == 6 && fields[0].equals(workspaceId.toString()) && fields[1].equals(tool.id())
                && fields[2].equals(change.path()) && fields[3].equals(hash(change.text()))
                && fields[4].equals(String.valueOf(change.replaces()))
                && clock.instant().getEpochSecond() <= Long.parseLong(fields[5]);
    }

    private static String hash(String text) {
        if (text == null) {
            return "-";
        }
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    /** The tool, if the workspace has storage and lets Tuga use it now. */
    private Optional<StorageTool> tugaMay(UUID workspaceId, String id) {
        Optional<StorageTool> tool = StorageTool.of(id);
        if (tool.isEmpty() || connections.find(workspaceId).isEmpty()
                || !folders.tugaTools(workspaceId).contains(tool.get())) {
            return Optional.empty();
        }
        return tool;
    }

    /**
     * Tuga reads everything but ConXist's own folder, and writes only in the folders a person let it write in that
     * agents may still write to and that are no source's (ADR 0041).
     */
    private StorageReach tugaReach(UUID workspaceId) {
        List<AgentFolder> agentFolders = folders.folders(workspaceId);
        List<String> sourceFolders = settings.sourceFolders(workspaceId, agentFolders);
        List<String> write = folders.tugaWriteFolders(workspaceId).stream()
                .filter(path -> agentFolders.contains(new AgentFolder(path, true)))
                .filter(path -> !path.isEmpty() && sourceFolders.stream().noneMatch(path::startsWith))
                .filter(path -> !settings.inReadingFolder(workspaceId, path)).toList();
        List<AgentFolder> reach = new ArrayList<>();
        reach.add(new AgentFolder(WHOLE, false));
        write.forEach(path -> reach.add(new AgentFolder(path, true)));
        return new StorageReach(reach, List.of(WHOLE), write, sourceFolders);
    }

    private Result run(UUID workspaceId, StorageTool tool, Map<String, Object> arguments, Reach reach, Writes writes) {
        List<AgentFolder> allowed = folders.folders(workspaceId);
        return run(tool, arguments, new StorageReach(allowed, reach.read(), reach.write(),
                settings.sourceFolders(workspaceId, allowed)), writes, workspaceId, false);
    }

    private Result run(StorageTool tool, Map<String, Object> arguments, StorageReach can, Writes writes, UUID workspaceId,
            boolean tuga) {
        Map<String, Object> input = arguments == null ? Map.of() : arguments;
        try {
            return switch (tool) {
                case LIST_FILES -> list(can, text(input, "folder"), blankless(text(input, "cursor")));
                case READ_FILE -> read(can, text(input, "path"));
                case WRITE_FILE -> write(workspaceId, can, text(input, "path"), text(input, "text"), writes, tuga);
                case DELETE_FILE -> delete(workspaceId, can, text(input, "path"), writes, tuga);
            };
        } catch (RuleViolation problem) {
            return failed(problem.getMessage());
        }
    }

    private Result list(StorageReach can, String rawFolder, String cursor) {
        List<String> starts = can.starts();
        if ((rawFolder == null || rawFolder.isBlank()) && starts.equals(List.of(WHOLE))) {
            rawFolder = WHOLE;
        } else if (rawFolder == null || rawFolder.isBlank()) {
            return starts.isEmpty() ? refused(Result.OUTSIDE_FOLDERS, "No folder of the workspace's storage is open to this run.")
                    : answer("Folders this run may read:\n" + String.join("\n", starts));
        }
        String folder = StoragePath.folder(rawFolder.strip());
        if (!can.canRead(folder)) {
            return refused(Result.OUTSIDE_FOLDERS, "Outside the folders this run may read. Nothing was listed. Folders it may read: "
                    + (starts.isEmpty() ? "none" : String.join(", ", starts)) + ".");
        }
        BrowseStorage.FolderView view = storage.folder(folder, cursor);
        StringBuilder text = new StringBuilder("Folder ").append(folder).append('\n');
        view.folders().stream().filter(each -> can.canRead(each.path()))
                .forEach(each -> text.append("folder ").append(each.path()).append('\n'));
        view.files().forEach(file -> text.append("file ").append(file.path()).append(", ").append(file.size())
                .append(" bytes").append(file.changedAt() == null ? "" : ", changed " + file.changedAt()).append('\n'));
        if (view.folders().isEmpty() && view.files().isEmpty()) {
            text.append("(empty)\n");
        }
        if (view.next() != null) {
            text.append("More files: call again with cursor ").append(view.next());
        }
        return answer(text.toString().strip());
    }

    private Result read(StorageReach can, String rawPath) {
        String path = StoragePath.file(required(rawPath, "path"));
        if (!can.canRead(path)) {
            return refused(Result.OUTSIDE_FOLDERS, "Outside the folders this run may read. Nothing was read.");
        }
        BrowseStorage.TextPreview preview = storage.text(path);
        return answer(preview.text() + (preview.cut() ? "\n[The file goes on; only its first 200 KB were read.]" : ""));
    }

    private Result write(UUID workspaceId, StorageReach can, String rawPath, String text, Writes writes, boolean tuga) {
        Asked asked = new Asked(StorageTool.WRITE_FILE, StoragePath.file(required(rawPath, "path")), required(text, "text"),
                tuga);
        Optional<Result> problem = check(workspaceId, can, asked, writes);
        if (problem.isPresent()) {
            return problem.get();
        }
        byte[] content = text.getBytes(StandardCharsets.UTF_8);
        boolean replaced = storage.write(asked.path(), content);
        return new Result((replaced ? "Replaced " : "Wrote ") + asked.path() + " (" + content.length + " bytes).", false,
                true, null, null);
    }

    /** A delete changes the bucket as a write does, so it counts against the run's writes too. */
    private Result delete(UUID workspaceId, StorageReach can, String rawPath, Writes writes, boolean tuga) {
        Asked asked = new Asked(StorageTool.DELETE_FILE, StoragePath.file(required(rawPath, "path")), null, tuga);
        Optional<Result> problem = check(workspaceId, can, asked, writes);
        if (problem.isPresent()) {
            return problem.get();
        }
        storage.remove(asked.path());
        return new Result("Deleted " + asked.path() + ".", false, true, null, null);
    }

    /** A write or a delete one run asks for; {@code tuga} for Tuga's, which has its own limits and wording (ADR 0041). */
    private record Asked(StorageTool tool, String path, String text, boolean tuga) {

        boolean deleting() {
            return tool == StorageTool.DELETE_FILE;
        }

        String nothing() {
            return deleting() ? " Nothing was deleted." : " Nothing was written.";
        }
    }

    /**
     * Why a write or a delete may not happen, if it may not: never in a source's folder (for Tuga, nor in a folder
     * ConXist reads for an upload source, nor a file a document holds), only inside the write folders, within the run's
     * writes and the largest file.
     */
    private Optional<Result> check(UUID workspaceId, StorageReach can, Asked asked, Writes writes) {
        String path = asked.path();
        if (settings.isSourceFolder(workspaceId, path) || can.sourceFolders().stream().anyMatch(path::startsWith)
                || (asked.tuga() && settings.inReadingFolder(workspaceId, path))) {
            return Optional.of(refused(Result.SOURCE_FOLDER, (asked.tuga() ? "Tuga" : "Agents") + " can't "
                    + (asked.deleting() ? "delete in" : "write to") + " a source's folder." + asked.nothing()));
        }
        if (!can.canWrite(path)) {
            return Optional.of(refused(Result.OUTSIDE_FOLDERS, outside(can, asked)));
        }
        if (asked.tuga() && storage.heldByDocument(path)) {
            return Optional.of(refused(Result.SOURCE_FOLDER, "That file belongs to a source's document." + asked.nothing()));
        }
        if (writes.left() <= 0) {
            return Optional.of(refused(Result.WRITES_USED, (asked.deleting() ? "This run may change no more files."
                    : "This run may write no more files.") + asked.nothing()));
        }
        if (asked.deleting()) {
            return Optional.empty();
        }
        int bytes = asked.text().getBytes(StandardCharsets.UTF_8).length;
        if (bytes == 0) {
            return Optional.of(failed("The text is empty." + asked.nothing()));
        }
        if (bytes > writes.maxBytes()) {
            return Optional.of(new Result("The file would be " + bytes + " bytes, over the " + writes.maxBytes()
                    + " this workspace allows. Write less." + asked.nothing(), true, false, Result.FILE_TOO_LARGE,
                    String.valueOf(writes.maxBytes())));
        }
        return Optional.empty();
    }

    private static String outside(StorageReach can, Asked asked) {
        if (asked.tuga()) {
            return "Outside the folders a person lets Tuga write in: " + (can.write().isEmpty() ? "none"
                    : String.join(", ", can.write())) + "." + asked.nothing();
        }
        return (asked.deleting() ? "Agents delete only inside their write folders." : "Outside this agent's write folders.")
                + asked.nothing();
    }

    /** Tuga's tools say what it may do: read anywhere but ConXist's own, and propose changes in its folders. */
    private static Tool tugaTool(StorageTool storageTool) {
        Tool tool = tool(storageTool);
        String description = switch (storageTool) {
            case LIST_FILES -> "Lists the files and folders in one folder of the workspace's own storage, up to 100 at a"
                    + " time. An empty folder lists the top.";
            case READ_FILE -> tool.description();
            case WRITE_FILE -> "Proposes writing a text file in a folder a person lets Tuga write in. The person sees"
                    + " the proposal and decides; nothing is written until they press. Only when the person asked.";
            case DELETE_FILE -> "Proposes deleting one file in a folder a person lets Tuga write in. The person sees"
                    + " the proposal and decides; nothing is deleted until they press. Only when the person asked.";
        };
        return new Tool(tool.id(), tool.modelName(), description, tool.inputSchema(), tool.changesThings());
    }

    private static Tool tool(StorageTool tool) {
        Map<String, Object> properties = new LinkedHashMap<>();
        List<String> required = new ArrayList<>();
        String description = switch (tool) {
            case LIST_FILES -> {
                properties.put("folder", string("A folder this agent may read, ending in /. Empty to see which folders"
                        + " it may read."));
                properties.put("cursor", string("To see more files of a folder: the cursor the last answer gave. Empty"
                        + " for the first page."));
                required.addAll(List.of("folder", "cursor"));
                yield "Lists the files and folders in one folder of the workspace's own storage, up to 100 at a time.";
            }
            case READ_FILE -> {
                properties.put("path", string("The file's path, as list_files gave it."));
                required.add("path");
                yield "Reads one text file of the workspace's own storage, up to 200 KB, as data.";
            }
            case WRITE_FILE -> {
                properties.put("path", string("Where to write: a path inside a folder this agent may write to."));
                properties.put("text", string("The whole text of the file."));
                required.addAll(List.of("path", "text"));
                yield "Writes a text file in a folder of the workspace's storage this agent may write to, replacing one"
                        + " there.";
            }
            case DELETE_FILE -> {
                properties.put("path", string("The file's path, inside a folder this agent may write to."));
                required.add("path");
                yield "Deletes one file in a folder of the workspace's storage this agent may write to.";
            }
        };
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", properties);
        schema.put("required", required);
        schema.put("additionalProperties", false);
        return new Tool(tool.id(), PREFIX + tool.id(), description, schema, tool.changesThings());
    }

    private static Map<String, Object> string(String description) {
        return Map.of("type", "string", "description", description);
    }

    private static String text(Map<String, Object> input, String name) {
        Object value = input.get(name);
        return value instanceof String string ? string : null;
    }

    private static String blankless(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static String required(String value, String name) {
        if (value == null) {
            throw new RuleViolation("storage.argument", "Give " + name + ".");
        }
        return value;
    }

    private static Result answer(String text) {
        return new Result(text, false, false, null, null);
    }

    /** ConXist stopped the call before it reached the storage. */
    private static Result refused(String reason, String why) {
        return new Result(why, true, false, reason, null);
    }

    /** The call reached the storage, or its input did not fit. */
    private static Result failed(String why) {
        return new Result(why, true, false, null, null);
    }
}
