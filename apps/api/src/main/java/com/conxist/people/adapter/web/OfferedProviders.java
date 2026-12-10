package com.conxist.people.adapter.web;

import java.util.List;

/** The providers ConXist has settings for, such as {@code google}, in the order the sign-in page shows them. */
public record OfferedProviders(List<String> ids) {

    public OfferedProviders {
        ids = List.copyOf(ids);
    }
}
