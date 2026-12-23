package pro.ra_tech.giga_ai_agent.domain.impl;

import io.vavr.control.Either;
import java.util.ArrayList;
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
import pro.ra_tech.giga_ai_agent.integration.api.CloudRuService;
import pro.ra_tech.giga_ai_agent.integration.rest.cloud_ru.model.CloudRuEmbeddingModel;

@Slf4j
public class CloudRuEmbeddingService extends BaseEmbeddingService {
    private final CloudRuService cloudRuService;
    private final CloudRuEmbeddingModel embeddingModel;
    private final int embeddingInputsMaxCount;

    public CloudRuEmbeddingService(
            Transactional trx,
            TagRepository tagRepo,
            SourceRepository sourceRepo,
            EmbeddingRepository embeddingRepo,
            CloudRuService cloudRuService,
            CloudRuEmbeddingModel embeddingModel,
            int embeddingInputsMaxCount) {
        super(trx, tagRepo, sourceRepo, embeddingRepo);
        this.cloudRuService = cloudRuService;
        this.embeddingModel = embeddingModel;
        this.embeddingInputsMaxCount = embeddingInputsMaxCount;
    }

    @Override
    protected Either<AppFailure, List<List<Double>>> createEmbeddings(List<String> chunks) {
        val vectors = new ArrayList<List<Double>>(chunks.size());

        for (int start = 0; start < chunks.size(); start += embeddingInputsMaxCount) {
            val end = Math.min(start + embeddingInputsMaxCount, chunks.size());
            val result = cloudRuService.createEmbeddings(chunks.subList(start, end), embeddingModel);

            if (result.isLeft()) {
                return result.peekLeft(failure -> log.error("Error getting cloud.ru embeddings", failure.getCause()))
                        .map(batch -> vectors);
            }

            vectors.addAll(result.get());
        }

        return Either.right(vectors);
    }

    @Override
    public Either<AppFailure, Void> createEmbedding(String text, long sourceId) {
        return cloudRuService
                .getEmbedding(text, embeddingModel)
                .map(result -> new CreateEmbeddingData(sourceId, result.vector(), text, embeddingModel()))
                .flatMap(data -> getEmbeddingRepo().createEmbedding(data))
                .peek(data -> log.info("Created cloud.ru embedding in db"))
                .map(data -> null);
    }

    @Override
    protected EmbeddingModel embeddingModel() {
        return EmbeddingModelMapper.toDbModel(embeddingModel);
    }

    @Override
    public Either<AppFailure, EmbeddingResult> getEmbedding(String input) {
        return cloudRuService
                .getEmbedding(input, embeddingModel)
                .map(result -> new EmbeddingResult(result.vector(), result.tokensUsage()));
    }
}
