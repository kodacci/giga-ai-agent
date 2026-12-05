package pro.ra_tech.giga_ai_agent.domain.impl;

import com.openai.client.OpenAIClient;
import com.openai.models.embeddings.CreateEmbeddingResponse;
import com.openai.models.embeddings.EmbeddingCreateParams;
import io.vavr.control.Either;
import io.vavr.control.Try;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import lombok.val;
import pro.ra_tech.giga_ai_agent.database.repos.api.EmbeddingRepository;
import pro.ra_tech.giga_ai_agent.database.repos.api.SourceRepository;
import pro.ra_tech.giga_ai_agent.database.repos.api.TagRepository;
import pro.ra_tech.giga_ai_agent.database.repos.impl.Transactional;
import pro.ra_tech.giga_ai_agent.database.repos.model.CreateEmbeddingData;
import pro.ra_tech.giga_ai_agent.database.repos.model.EmbeddingModel;
import pro.ra_tech.giga_ai_agent.domain.model.EmbeddingResult;
import pro.ra_tech.giga_ai_agent.failure.AppFailure;
import pro.ra_tech.giga_ai_agent.failure.IntegrationFailure;
import pro.ra_tech.giga_ai_agent.integration.rest.cloud_ru.model.CloudRuEmbeddingModel;

@Slf4j
public class CloudRuEmbeddingService extends BaseEmbeddingService {
    private final OpenAIClient client;
    private final CloudRuEmbeddingModel embeddingModel;
    private final int embeddingInputsMaxCount;

    public CloudRuEmbeddingService(
            Transactional trx,
            TagRepository tagRepo,
            SourceRepository sourceRepo,
            EmbeddingRepository embeddingRepo,
            final OpenAIClient client,
            CloudRuEmbeddingModel embeddingModel,
            int embeddingInputsMaxCount) {
        super(trx, tagRepo, sourceRepo, embeddingRepo);
        this.client = client;
        this.embeddingModel = embeddingModel;
        this.embeddingInputsMaxCount = embeddingInputsMaxCount;
    }

    private AppFailure toFailure(Throwable cause) {
        return new IntegrationFailure(
                IntegrationFailure.Code.CLOUD_RU_INTEGRATION_FAILURE, getClass().getName(), cause);
    }

    private Either<AppFailure, CreateEmbeddingResponse> createBatch(List<String> batch) {
        return Try.of(() -> client.embeddings()
                        .create(EmbeddingCreateParams.builder()
                                .model(embeddingModel.toString())
                                .inputOfArrayOfStrings(batch)
                                .build()))
                .toEither()
                .mapLeft(this::toFailure);
    }

    @Override
    protected Either<AppFailure, List<List<Double>>> createEmbeddings(List<String> chunks) {
        val vectors = new ArrayList<List<Double>>(Collections.nCopies(chunks.size(), List.of()));
        var totalCost = 0L;

        for (int start = 0; start < chunks.size(); start += embeddingInputsMaxCount) {
            val end = Math.min(start + embeddingInputsMaxCount, chunks.size());
            val result = createBatch(chunks.subList(start, end));

            if (result.isLeft()) {
                return result.peekLeft(failure -> log.error("Error getting cloud.ru embeddings", failure.getCause()))
                        .map(res -> vectors);
            }

            val res = result.get();
            val batchStart = start;
            res.data()
                    .forEach(data -> vectors.set(
                            batchStart + (int) data.index(),
                            data.embedding().stream().map(Float::doubleValue).toList()));
            totalCost += res.usage().promptTokens();
        }

        log.info("Created {} cloud.ru embeddings, total cost: {}", chunks.size(), totalCost);
        return Either.right(vectors);
    }

    @Override
    public Either<AppFailure, Void> createEmbedding(String text, long sourceId) {
        return createBatch(List.of(text))
                .flatMap(res -> Try.of(() -> new CreateEmbeddingData(sourceId, toVector(res), text, embeddingModel()))
                        .toEither()
                        .mapLeft(this::toFailure))
                .flatMap(data -> getEmbeddingRepo().createEmbedding(data))
                .peek(data -> log.info("Created cloud.ru embedding in db"))
                .map(data -> null);
    }

    @Override
    protected EmbeddingModel embeddingModel() {
        return EmbeddingModelMapper.toDbModel(embeddingModel);
    }

    private EmbeddingResult toEmbeddingResult(CreateEmbeddingResponse response) {
        return new EmbeddingResult(toVector(response), (int) response.usage().promptTokens());
    }

    @Override
    public Either<AppFailure, EmbeddingResult> getEmbedding(String input) {
        return Try.of(() -> client.embeddings()
                        .create(EmbeddingCreateParams.builder()
                                .model(embeddingModel.toString())
                                .input(input)
                                .build()))
                .toEither()
                .map(this::toEmbeddingResult)
                .mapLeft(this::toFailure);
    }
}
