package com.conxist.connectors.application;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import com.conxist.connectors.LiveMeetings;
import com.conxist.connectors.McpToolbox;
import com.conxist.connectors.domain.ConnectionRole;
import com.conxist.connectors.domain.McpServer;
import com.conxist.platform.Conflict;
import com.conxist.platform.CurrentWorkspace;
import com.conxist.platform.NotFound;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Plaud's view in Sources (ADR 0030): a person looks through their meetings on a Plaud MCP server the workspace added.
 * Each look calls Plaud's read tools, the ones the workspace allowed, through the same toolbox runs use; nothing is
 * kept, and nothing Plaud answers is ever followed as an instruction.
 */
public final class BrowsePlaud implements LiveMeetings {

    public static final String VIEW = "plaud";
    public static final int PAGE_SIZE = 20;
    /** Lines per page of a transcript: few enough that a page stays under the toolbox's answer cap. */
    static final int TRANSCRIPT_PAGE_SIZE = 200;
    private static final Pattern FILE_ID = Pattern.compile("[A-Za-z0-9_-]{1,128}");
    private static final Pattern CURSOR = Pattern.compile("[A-Za-z0-9_=+/-]{1,2048}");
    private static final Logger log = LoggerFactory.getLogger(BrowsePlaud.class);

    private final McpServerRepository servers;
    private final McpCatalogue catalogue;
    private final CallMcpTools toolbox;
    private final PlaudAnswers answers;
    private final CurrentWorkspace workspace;

    public BrowsePlaud(McpServerRepository servers, McpCatalogue catalogue, CallMcpTools toolbox, PlaudAnswers answers,
            CurrentWorkspace workspace) {
        this.servers = servers;
        this.catalogue = catalogue;
        this.toolbox = toolbox;
        this.answers = answers;
        this.workspace = workspace;
    }

    /** @param more whether an older page may follow */
    public record MeetingsPage(List<PlaudAnswers.Meeting> meetings, boolean more) {
    }

    /** One page of the recordings, newest first, from page 1. */
    public MeetingsPage meetings(UUID serverId, int page) {
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("page", Math.max(1, Math.min(page, 1_000)));
        arguments.put("page_size", PAGE_SIZE);
        String answer = call(serverId, "list_files", arguments);
        List<PlaudAnswers.Meeting> meetings = read(() -> answers.meetings(answer));
        return new MeetingsPage(meetings, meetings.size() >= PAGE_SIZE);
    }

    public List<PlaudAnswers.Note> notes(UUID serverId, String fileId) {
        String answer = call(serverId, "get_note", Map.of("file_id", fileId(fileId)));
        return read(() -> answers.notes(answer));
    }

    /** One page of the transcript; null while Plaud is still transcribing. */
    public PlaudAnswers.TranscriptPage transcript(UUID serverId, String fileId, String cursor) {
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("file_id", fileId(fileId));
        arguments.put("limit", TRANSCRIPT_PAGE_SIZE);
        if (cursor != null && !cursor.isEmpty()) {
            if (!CURSOR.matcher(cursor).matches()) {
                throw new NotFound("plaud.page-gone", "This page of the transcript is gone. Open the meeting again.");
            }
            arguments.put("cursor", cursor);
        }
        String answer = call(serverId, "get_transcript", arguments);
        return read(() -> answers.transcript(answer));
    }

    /** Transcript pages read for one flow run at most; a longer one is cut at {@link #MAX_CHARACTERS} anyway. */
    static final int MAX_TRANSCRIPT_PAGES = 50;

    /**
     * The newest recording Plaud has written a transcript for, with that transcript, for a flow that runs on this
     * connection (ADR 0054); recordings still being transcribed are passed over.
     */
    @Override
    public Optional<Meeting> newest(UUID serverId) {
        for (PlaudAnswers.Meeting meeting : meetings(serverId, 1).meetings()) {
            PlaudAnswers.TranscriptPage first = transcript(serverId, meeting.id(), null);
            if (first != null) {
                return Optional.of(new Meeting(meeting.id(), meeting.title(), meeting.recordedAt(),
                        text(serverId, meeting.id(), first)));
            }
        }
        return Optional.empty();
    }

    @Override
    public Optional<String> text(UUID serverId, String meetingId) {
        PlaudAnswers.TranscriptPage first;
        try {
            first = transcript(serverId, meetingId, null);
        } catch (NotFound gone) {
            return Optional.empty();
        }
        return first == null ? Optional.empty() : Optional.of(text(serverId, meetingId, first));
    }

    /** The transcript from its first page on, one line per speaker turn, cut at {@link #MAX_CHARACTERS}. */
    private String text(UUID serverId, String fileId, PlaudAnswers.TranscriptPage first) {
        StringBuilder text = new StringBuilder();
        PlaudAnswers.TranscriptPage page = first;
        for (int read = 1; page != null; read++) {
            page.lines().forEach(line -> text.append(line.speaker() == null || line.speaker().isBlank() ? ""
                    : line.speaker() + ": ").append(line.text()).append('\n'));
            String next = page.next();
            if (next == null || next.isEmpty() || read >= MAX_TRANSCRIPT_PAGES || text.length() >= MAX_CHARACTERS) {
                break;
            }
            page = transcript(serverId, fileId, next);
        }
        return text.length() > MAX_CHARACTERS ? text.substring(0, MAX_CHARACTERS) : text.toString().strip();
    }

    /** An answer ConXist can't read is said plainly, never shown half-read. */
    private static <T> T read(Supplier<T> reading) {
        try {
            return reading.get();
        } catch (RuntimeException unreadable) {
            log.info("A Plaud answer could not be read: {}", unreadable.getClass().getSimpleName());
            throw new Conflict("plaud.unreadable", "Plaud answered in a way ConXist can't read. Try again later.");
        }
    }

    private String call(UUID serverId, String tool, Map<String, Object> arguments) {
        McpServer server = servers.find(workspace.id(), serverId)
                .filter(found -> catalogue.at(found.address()).filter(s -> VIEW.equals(s.id())).isPresent())
                .orElseThrow(() -> new NotFound("plaud.not-found", "This Plaud server is no longer in this workspace."));
        if (!catalogue.plays(server, ConnectionRole.SOURCE)) {
            throw new Conflict("plaud.not-a-source", server.name()
                    + " isn't a source. Give it the Source role in Settings › Connections to see it here.");
        }
        if (!server.allows(tool)) {
            throw new Conflict("plaud.tool-not-allowed", "Allow " + tool + " for " + server.name()
                    + " in Settings › Connections to see this.");
        }
        if (server.status() == McpServer.Status.SIGN_IN_NEEDED) {
            throw signInNeeded(server);
        }
        McpToolbox.Result result = toolbox.callForView(ConnectionRole.SOURCE, new McpToolbox.ToolRef(serverId, tool), arguments);
        if (result.error()) {
            // Only ids: an error may quote what Plaud holds.
            log.info("Workspace {}: Plaud view call {} on MCP server {} failed", server.workspaceId(), tool, serverId);
            boolean refused = servers.find(workspace.id(), serverId)
                    .map(after -> after.status() == McpServer.Status.SIGN_IN_NEEDED).orElse(false);
            throw refused ? signInNeeded(server) : new Conflict("plaud.unreachable",
                    server.name() + " didn't answer. Try again in a moment.");
        }
        return result.text();
    }

    private static Conflict signInNeeded(McpServer server) {
        return new Conflict("plaud.sign-in-needed", server.name() + " needs you to sign in again in Settings › Connections.");
    }

    private static String fileId(String fileId) {
        if (fileId == null || !FILE_ID.matcher(fileId).matches()) {
            throw new NotFound("plaud.meeting-not-found", "This meeting is not in Plaud.");
        }
        return fileId;
    }
}
