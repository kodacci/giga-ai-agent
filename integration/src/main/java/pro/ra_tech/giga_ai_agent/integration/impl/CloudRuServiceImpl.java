package pro.ra_tech.giga_ai_agent.integration.impl;

import com.openai.client.OpenAIClient;
import com.openai.errors.OpenAIServiceException;
import com.openai.models.embeddings.CreateEmbeddingResponse;
import com.openai.models.embeddings.Embedding;
import com.openai.models.embeddings.EmbeddingCreateParams;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Timer;
import io.vavr.control.Either;
import io.vavr.control.Try;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.Callable;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import lombok.val;
import pro.ra_tech.giga_ai_agent.failure.AppFailure;
import pro.ra_tech.giga_ai_agent.failure.IntegrationFailure;
import pro.ra_tech.giga_ai_agent.integration.api.CloudRuService;
import pro.ra_tech.giga_ai_agent.integration.rest.cloud_ru.model.CloudRuEmbeddingModel;
import pro.ra_tech.giga_ai_agent.integration.rest.cloud_ru.model.CloudRuEmbeddingResult;

@Slf4j
@RequiredArgsConstructor
public class CloudRuServiceImpl implements CloudRuService {
    private final OpenAIClient client;

    private final Timer createEmbeddingsTimer;
    private final Counter createEmbeddings4xxCounter;
    private final Counter createEmbeddings5xxCounter;

    private final Timer getEmbeddingTimer;
    private final Counter getEmbedding4xxCounter;
    private final Counter getEmbedding5xxCounter;

    private AppFailure toFailure(Throwable cause) {
        return new IntegrationFailure(
                IntegrationFailure.Code.CLOUD_RU_INTEGRATION_FAILURE, getClass().getName(), cause);
    }

    @Override
    public Either<AppFailure, List<List<Double>>> createEmbeddings(List<String> input, CloudRuEmbeddingModel model) {
        return meteredCall(
                createEmbeddingsTimer,
                createEmbeddings4xxCounter,
                createEmbeddings5xxCounter,
                () -> toVectors(client.embeddings()
                        .create(EmbeddingCreateParams.builder()
                                .model(model.toString())
                                .inputOfArrayOfStrings(input)
                                .build())));
    }

    @Override
    public Either<AppFailure, CloudRuEmbeddingResult> getEmbedding(String input, CloudRuEmbeddingModel model) {
        return meteredCall(
                getEmbeddingTimer,
                getEmbedding4xxCounter,
                getEmbedding5xxCounter,
                () -> toResult(client.embeddings()
                        .create(EmbeddingCreateParams.builder()
                                .model(model.toString())
                                .input(input)
                                .build())));
    }

    private <T> Either<AppFailure, T> meteredCall(
            Timer timer, Counter status4xxCounter, Counter status5xxCounter, Callable<T> call) {
        return Try.of(() -> timer.recordCallable(call)).toEither().mapLeft(cause -> {
            recordError(cause, status4xxCounter, status5xxCounter);
            return toFailure(cause);
        });
    }

    private void recordError(Throwable cause, Counter status4xxCounter, Counter status5xxCounter) {
        if (cause instanceof OpenAIServiceException serviceException) {
            val statusCode = serviceException.statusCode();
            if (statusCode >= 400 && statusCode < 500) {
                status4xxCounter.increment();
            } else if (statusCode >= 500 && statusCode < 600) {
                status5xxCounter.increment();
            }
        }
    }

    private List<List<Double>> toVectors(CreateEmbeddingResponse response) {
        log.info(
                "Got {} cloud.ru embeddings with overall cost {}",
                response.data().size(),
                response.usage().promptTokens());
        return response.data().stream()
                .sorted(Comparator.comparingLong(Embedding::index))
                .map(data -> data.embedding().stream().map(Float::doubleValue).toList())
                .toList();
    }

    private CloudRuEmbeddingResult toResult(CreateEmbeddingResponse response) {
        return new CloudRuEmbeddingResult(
                toVector(response), (int) response.usage().promptTokens());
    }

    private List<Double> toVector(CreateEmbeddingResponse response) {
        return response.data().stream()
                .findFirst()
                .map(data -> data.embedding().stream().map(Float::doubleValue).toList())
                .orElse(List.of());
    }
}
