package com.conxist.sources;

/** Lets another module add a source to the current workspace, as a person does from the app. */
public interface NewSources {

    /** Adds the source; fails when the workspace already has a source of that name. */
    SourceSummary add(Provider provider, String name);
}
