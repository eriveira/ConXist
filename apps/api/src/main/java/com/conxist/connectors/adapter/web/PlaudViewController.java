package com.conxist.connectors.adapter.web;

import java.util.List;
import java.util.UUID;
import com.conxist.connectors.application.BrowsePlaud;
import com.conxist.connectors.application.PlaudAnswers;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Plaud's view in Sources (ADR 0029): reads a person's meetings live from a Plaud MCP server the workspace added. The
 * answers are customer data: never cached by the browser, never kept.
 */
@RestController
@RequestMapping("/api/mcps/{serverId}/plaud")
class PlaudViewController {

    private final BrowsePlaud plaud;

    PlaudViewController(BrowsePlaud plaud) {
        this.plaud = plaud;
    }

    @GetMapping("/meetings")
    ResponseEntity<BrowsePlaud.MeetingsPage> meetings(@PathVariable UUID serverId,
            @RequestParam(defaultValue = "1") @Min(1) @Max(1_000) int page) {
        return noStore(plaud.meetings(serverId, page));
    }

    @GetMapping("/meetings/{fileId}/notes")
    ResponseEntity<List<PlaudAnswers.Note>> notes(@PathVariable UUID serverId, @PathVariable @Size(max = 128) String fileId) {
        return noStore(plaud.notes(serverId, fileId));
    }

    /** One page of the transcript; {@code ready} is false while Plaud is still transcribing. */
    @GetMapping("/meetings/{fileId}/transcript")
    ResponseEntity<TranscriptView> transcript(@PathVariable UUID serverId, @PathVariable @Size(max = 128) String fileId,
            @RequestParam(required = false) @Size(max = 2048) String cursor) {
        PlaudAnswers.TranscriptPage page = plaud.transcript(serverId, fileId, cursor);
        return noStore(page == null ? new TranscriptView(false, List.of(), null)
                : new TranscriptView(true, page.lines(), page.next()));
    }

    record TranscriptView(boolean ready, List<PlaudAnswers.Line> lines, String next) {
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
