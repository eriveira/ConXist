package com.conxist.runs.application;

import java.util.List;

/**
 * One provider's embedding models, called through Spring AI (ADR 0070). The texts are customer data: an adapter sends
 * them to the provider only, never to a log or an error.
 */
public interface EmbeddingPort {

    /** The provider whose key calls these models, such as {@code openai}. */
    String provider();

    /** One vector of {@code dimensions} numbers per text, in order; throws {@link ModelPort.Failure} when it fails. */
    List<float[]> embed(ApiKey key, String model, int dimensions, List<String> texts);
}
