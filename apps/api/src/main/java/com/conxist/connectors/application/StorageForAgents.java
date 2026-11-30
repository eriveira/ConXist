package com.conxist.connectors.application;

import java.nio.charset.StandardCharsets;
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
import com.conxist.platform.RuleViolation;

/**
 * The workspace's own storage as an agent's tool (ADR 0037), through the same calls as the storage explorer. Each call
 * reads what the workspace allows now: a tool it no longer allows, or a folder outside the agent's reach, is refused
 * with words the model can act on, and nothing is read or written.
 */
public final class StorageForAgents implements AgentFiles {

    static final String PREFIX = "storage_";
    /** The workspace's own folder as a whole: every path inside it. */
    private static final String WHOLE = "";

    private final AllowedAgentStorage settings;
    private final AgentStorageRepository folders;
    private final StorageRepository connections;
    private final BrowseStorage storage;
    private final CurrentWorkspace workspace;

    public StorageForAgents(AllowedAgentStorage settings, AgentStorageRepository folders, StorageRepository connections,
            BrowseStorage storage, CurrentWorkspace workspace) {
        this.settings = settings;
        this.folders = folders;
        this.connections = connections;
        this.storage = storage;
        this.workspace = workspace;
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
            Result problem = check(workspaceId, tool.get(), tugaReach(workspaceId), path, content, writes, true);
            if (problem != null) {
                return new Proposal(problem, null);
            }
            boolean there = storage.has(path);
            if (tool.get() == StorageTool.DELETE_FILE && !there) {
                return new Proposal(failed("There is no file " + path + ". Nothing was proposed."), null);
            }
            String verb = tool.get() == StorageTool.DELETE_FILE ? "Deleting " : there ? "Replacing " : "Writing ";
            return new Proposal(answer(verb + path + " is shown to the person as a proposal. Nothing changes until"
                    + " they press for it in the chat; do not say it is done."),
                    new Change(tool.get().id(), path, content, there));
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
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("path", change.path());
        if (change.text() != null) {
            input.put("text", change.text());
        }
        return run(tool.get(), input, tugaReach(workspaceId), writes, workspaceId, true);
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
                .filter(path -> !path.isEmpty() && sourceFolders.stream().noneMatch(path::startsWith)).toList();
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
        String path = StoragePath.file(required(rawPath, "path"));
        Result problem = check(workspaceId, StorageTool.WRITE_FILE, can, path, required(text, "text"), writes, tuga);
        if (problem != null) {
            return problem;
        }
        byte[] content = text.getBytes(StandardCharsets.UTF_8);
        boolean replaced = storage.write(path, content);
        return new Result((replaced ? "Replaced " : "Wrote ") + path + " (" + content.length + " bytes).", false, true,
                null, null);
    }

    /** A delete changes the bucket as a write does, so it counts against the run's writes too. */
    private Result delete(UUID workspaceId, StorageReach can, String rawPath, Writes writes, boolean tuga) {
        String path = StoragePath.file(required(rawPath, "path"));
        Result problem = check(workspaceId, StorageTool.DELETE_FILE, can, path, null, writes, tuga);
        if (problem != null) {
            return problem;
        }
        storage.remove(path);
        return new Result("Deleted " + path + ".", false, true, null, null);
    }

    /**
     * Why a write or a delete may not happen, or null when it may: never in a source's folder, only inside the write
     * folders, within the run's writes and the largest file.
     */
    private Result check(UUID workspaceId, StorageTool tool, StorageReach can, String path, String text, Writes writes,
            boolean tuga) {
        boolean deleting = tool == StorageTool.DELETE_FILE;
        String nothing = deleting ? " Nothing was deleted." : " Nothing was written.";
        String who = tuga ? "Tuga" : "Agents";
        if (settings.isSourceFolder(workspaceId, path) || can.sourceFolders().stream().anyMatch(path::startsWith)) {
            return refused(Result.SOURCE_FOLDER, who + " can't " + (deleting ? "delete in" : "write to")
                    + " a source's folder." + nothing);
        }
        if (!can.canWrite(path)) {
            return refused(Result.OUTSIDE_FOLDERS, tuga
                    ? "Outside the folders a person lets Tuga write in: " + (can.write().isEmpty() ? "none"
                            : String.join(", ", can.write())) + "." + nothing
                    : deleting ? "Agents delete only inside their write folders." + nothing
                            : "Outside this agent's write folders." + nothing);
        }
        if (writes.left() <= 0) {
            return refused(Result.WRITES_USED, (deleting ? "This run may change no more files."
                    : "This run may write no more files.") + nothing);
        }
        if (deleting) {
            return null;
        }
        byte[] content = text.getBytes(StandardCharsets.UTF_8);
        if (content.length == 0) {
            return failed("The text is empty." + nothing);
        }
        if (content.length > writes.maxBytes()) {
            return new Result("The file would be " + content.length + " bytes, over the " + writes.maxBytes()
                    + " this workspace allows. Write less." + nothing, true, false, Result.FILE_TOO_LARGE,
                    String.valueOf(writes.maxBytes()));
        }
        return null;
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
