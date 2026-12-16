package com.conxist.runs.application;

import java.util.List;
import com.conxist.knowledge.Embedder;

/**
 * Embeds for the knowledge module (ADR 0070) with the current workspace's key for the embedding provider: its own when
 * it connected one in Settings, LLM providers, else the one set on this computer.
 */
public final class WorkspaceEmbeddings implements Embedder {

    private final EmbeddingPort port;
    private final ProviderKeys keys;

    public WorkspaceEmbeddings(EmbeddingPort port, ProviderKeys keys) {
        this.port = port;
        this.keys = keys;
    }

    @Override
    public boolean ready() {
        return ownKey().isPresent();
    }

    /**
     * Only the workspace's own key (owner, 2026-12-16: "on the workspace OpenAI key"): indexing sends meetings on its
     * own, so it never runs on a key set for this computer, which would send every workspace's meetings unasked.
     */
    private java.util.Optional<ProviderKeys.Key> ownKey() {
        return keys.current(port.provider()).filter(key -> key.source() == ProviderKeys.Source.WORKSPACE);
    }

    @Override
    public List<float[]> embed(String model, List<String> texts) {
        ProviderKeys.Key key = ownKey().orElseThrow(() -> new Failure(
                "Connect OpenAI in Settings, LLM providers, to search meetings.", null));
        try {
            List<float[]> vectors = port.embed(key.value(), model, DIMENSIONS, texts);
            if (vectors.size() != texts.size() || vectors.stream().anyMatch(vector -> vector.length != DIMENSIONS)) {
                throw new Failure("The embedding model gave back an answer ConXist can't use.", null);
            }
            return vectors;
        } catch (ModelPort.Failure failure) {
            throw new Failure(failure.getMessage(), failure);
        }
    }
}
