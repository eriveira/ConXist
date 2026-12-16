/**
 * Knowledge (ADR 0070): ConXist cuts the workspace's kept meetings into passages, turns each into a vector with the
 * workspace's embedding model, and keeps both, the passage's words sealed, so that agents, Tuga and people can find the
 * passages closest to a question. It reads meetings only through Capture's published API and calls the embedding model
 * only through {@link com.conxist.knowledge.Embedder}, which the runs module answers through Spring AI.
 */
package com.conxist.knowledge;
