package com.conxist.knowledge;

import java.util.List;

/**
 * Turns text into vectors for the current workspace, with the embedding model it picked (ADR 0070). The runs module
 * answers, through Spring AI, on the workspace's own key for the provider, else the one set on this computer; the text
 * is customer data and is never logged.
 */
public interface Embedder {

    /** How many numbers each vector holds; every model is asked for this many, so one column fits them all. */
    int DIMENSIONS = 1536;

    /** The embedding models a workspace may pick, the first one where a workspace starts. */
    List<String> MODELS = List.of("text-embedding-3-small", "text-embedding-3-large");

    /** Whether the provider of these models is connected for the current workspace. */
    boolean ready();

    /** One vector of {@link #DIMENSIONS} numbers per text, in the same order. */
    List<float[]> embed(String model, List<String> texts);

    /** The provider refused the key, or could not answer; the message is safe to show and never quotes the text. */
    final class Failure extends RuntimeException {

        public Failure(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
