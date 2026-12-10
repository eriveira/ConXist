package com.conxist.sources;

import static com.conxist.sources.Availability.LIVE;
import static com.conxist.sources.Availability.PREVIEW;
import static com.conxist.sources.SourceCategory.CAPTURE;

/**
 * What a kept source is. Only what works is listed (owner, 2026-11-27): repositories and storage are connections
 * now (ADR 0032, ADR 0055), and what is still planned is on the product page, not here.
 */
public enum Provider {
    UPLOAD(CAPTURE, LIVE, "File upload", false),
    /** Preview until one real Plaud Team signs in (ADR 0003); the code path itself is the live one. */
    PLAUD(CAPTURE, PREVIEW, "Plaud", true);

    private final SourceCategory category;
    private final Availability availability;
    private final String displayName;
    private final boolean signInRequired;

    Provider(SourceCategory category, Availability availability, String displayName, boolean signInRequired) {
        this.category = category;
        this.availability = availability;
        this.displayName = displayName;
        this.signInRequired = signInRequired;
    }

    public SourceCategory category() {
        return category;
    }

    public Availability availability() {
        return availability;
    }

    public String displayName() {
        return displayName;
    }

    public boolean signInRequired() {
        return signInRequired;
    }
}
