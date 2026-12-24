package pro.ra_tech.giga_ai_agent.domain.impl;

import io.vavr.control.Either;
import pro.ra_tech.giga_ai_agent.database.repos.api.EmbeddingRepository;
import pro.ra_tech.giga_ai_agent.database.repos.api.EmbeddingsRecalculationTaskRepository;
import pro.ra_tech.giga_ai_agent.database.repos.model.EmbeddingModel;
import pro.ra_tech.giga_ai_agent.failure.AppFailure;
import pro.ra_tech.giga_ai_agent.integration.api.CloudRuService;
import pro.ra_tech.giga_ai_agent.integration.api.KafkaService;
import pro.ra_tech.giga_ai_agent.integration.config.cloud_ru.CloudRuProps;
import pro.ra_tech.giga_ai_agent.integration.rest.cloud_ru.model.CloudRuEmbeddingModel;
import pro.ra_tech.giga_ai_agent.integration.rest.cloud_ru.model.CloudRuEmbeddingResult;

public class CloudRuEmbeddingsRecalculationService extends BaseEmbeddingsRecalculationService {
    private final CloudRuService cloudRuService;
    private final CloudRuEmbeddingModel embeddingModel;
    private final EmbeddingModel dbModel;

    public CloudRuEmbeddingsRecalculationService(
            EmbeddingsRecalculationTaskRepository taskRepo,
            EmbeddingRepository embeddingRepo,
            KafkaService kafkaService,
            CloudRuService cloudRuService,
            CloudRuProps props) {
        super(taskRepo, embeddingRepo, kafkaService);
        this.cloudRuService = cloudRuService;
        this.embeddingModel = props.embeddingModel();
        this.dbModel = EmbeddingModelMapper.toDbModel(props.embeddingModel());
    }

    @Override
    public Either<AppFailure, Void> recalculateEmbedding(long embeddingId) {
        return getEmbeddingRepo()
                .findById(embeddingId)
                .flatMap(data -> cloudRuService.getEmbedding(data.textData(), embeddingModel))
                .map(CloudRuEmbeddingResult::vector)
                .flatMap(vector -> checkAndWriteVector(vector, embeddingId, dbModel))
                .mapToVoid();
    }
}
