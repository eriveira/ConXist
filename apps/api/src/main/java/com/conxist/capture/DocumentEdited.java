package com.conxist.capture;

import java.time.Instant;
import java.util.UUID;

/**
 * Published when a person corrected a captured meeting's text in ConXist, or put back the meeting as it was imported
 * (ADR 0009), so that what other modules made from the old text is made again. Carries no title or text.
 */
public record DocumentEdited(UUID documentId, UUID workspaceId, UUID sourceId, Instant editedAt) {
}
