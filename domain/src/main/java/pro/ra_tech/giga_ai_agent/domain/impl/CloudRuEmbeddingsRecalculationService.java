package pro.ra_tech.giga_ai_agent.domain.impl;

import com.openai.client.OpenAIClient;
import com.openai.models.embeddings.EmbeddingCreateParams;
import com.openai.models.embeddings.EmbeddingModel;
import com.openai.services.blocking.EmbeddingService;
import io.vavr.control.Either;
import io.vavr.control.Try;
import java.util.List;
import pro.ra_tech.giga_ai_agent.database.repos.api.EmbeddingRepository;
import pro.ra_tech.giga_ai_agent.database.repos.api.EmbeddingsRecalculationTaskRepository;
import pro.ra_tech.giga_ai_agent.database.repos.model.EmbeddingPersistentData;
import pro.ra_tech.giga_ai_agent.failure.AppFailure;
import pro.ra_tech.giga_ai_agent.failure.IntegrationFailure;
import pro.ra_tech.giga_ai_agent.integration.api.KafkaService;
import pro.ra_tech.giga_ai_agent.integration.config.cloud_ru.CloudRuProps;

public class CloudRuEmbeddingsRecalculationService extends BaseEmbeddingsRecalculationService {
    private final EmbeddingService embeddingService;
    private final EmbeddingModel embeddingModel;
    private final pro.ra_tech.giga_ai_agent.database.repos.model.EmbeddingModel dbModel;

    public CloudRuEmbeddingsRecalculationService(
            EmbeddingsRecalculationTaskRepository taskRepo,
            EmbeddingRepository embeddingRepo,
            KafkaService kafkaService,
            OpenAIClient cloudRuClient,
            CloudRuProps props) {
        super(taskRepo, embeddingRepo, kafkaService);
        this.embeddingService = cloudRuClient.embeddings();
        this.embeddingModel = EmbeddingModel.of(props.embeddingModel().toString());
        this.dbModel = EmbeddingModelMapper.toDbModel(props.embeddingModel());
    }

    private AppFailure toFailure(Throwable cause) {
        return new IntegrationFailure(
                IntegrationFailure.Code.CLOUD_RU_INTEGRATION_FAILURE, getClass().getName(), cause);
    }

    private Either<AppFailure, List<Double>> getEmbedding(EmbeddingPersistentData data) {
        return Try.of(() -> embeddingService.create(EmbeddingCreateParams.builder()
                        .input(data.textData())
                        .model(embeddingModel)
                        .build()))
                .toEither()
                .map(this::toVector)
                .mapLeft(this::toFailure);
    }

    @Override
    public Either<AppFailure, Void> recalculateEmbedding(long embeddingId) {
        return getEmbeddingRepo()
                .findById(embeddingId)
                .flatMap(this::getEmbedding)
                .flatMap(vector -> checkAndWriteVector(vector, embeddingId, dbModel))
                .mapToVoid();
    }
}
