package com.conxist.runs.adapter.model;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import com.conxist.runs.application.ApiKey;
import com.conxist.runs.application.EmbeddingPort;
import com.openai.client.OpenAIClient;
import com.openai.client.okhttp.OpenAIOkHttpClient;
import org.springframework.ai.document.MetadataMode;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.ai.openai.OpenAiEmbeddingModel;
import org.springframework.ai.openai.OpenAiEmbeddingOptions;

/**
 * OpenAI's embedding models through Spring AI's OpenAI embedding model (ADR 0070), each asked for the same number of
 * dimensions so one column holds every model's vectors. Like {@link OpenAiModel}, ConXist builds the client from the key
 * and the configured address, so nothing is read from this computer's environment; keys and texts are never logged.
 */
public final class OpenAiEmbeddings implements EmbeddingPort {

    private static final int MAX_CLIENTS = 32;
    private static final Duration TIMEOUT = Duration.ofSeconds(60);

    private final String baseUrl;
    private final Map<ApiKey, OpenAiEmbeddingModel> models = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<ApiKey, OpenAiEmbeddingModel> eldest) {
            return size() > MAX_CLIENTS;
        }
    };

    /** @param baseUrl the API's address, ending in {@code /v1}; blank for OpenAI's own */
    public OpenAiEmbeddings(String baseUrl) {
        this.baseUrl = baseUrl == null || baseUrl.isBlank() ? OpenAiModel.OPENAI_URL : baseUrl;
    }

    @Override
    public String provider() {
        return OpenAiModel.PROVIDER;
    }

    @Override
    public List<float[]> embed(ApiKey key, String model, int dimensions, List<String> texts) {
        OpenAiEmbeddingOptions options = (OpenAiEmbeddingOptions) OpenAiEmbeddingOptions.builder()
                .dimensions(dimensions).model(model).apiKey(key.value()).baseUrl(baseUrl).maxRetries(0)
                .timeout(TIMEOUT).build();
        try {
            EmbeddingResponse response = model(key, options).call(new EmbeddingRequest(texts, options));
            return response.getResults().stream().sorted(java.util.Comparator.comparingInt(Embedding::getIndex))
                    .map(Embedding::getOutput).toList();
        } catch (RuntimeException failure) {
            throw OpenAiModel.failure(failure, "embed meetings");
        }
    }

    private OpenAiEmbeddingModel model(ApiKey key, OpenAiEmbeddingOptions options) {
        synchronized (models) {
            return models.computeIfAbsent(key, any -> {
                OpenAIClient client = OpenAIOkHttpClient.builder().apiKey(key.value()).baseUrl(baseUrl).maxRetries(0)
                        .timeout(TIMEOUT).build();
                return new OpenAiEmbeddingModel(client, MetadataMode.NONE, options);
            });
        }
    }
}
