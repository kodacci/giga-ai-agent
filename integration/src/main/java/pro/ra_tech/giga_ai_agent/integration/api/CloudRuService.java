package pro.ra_tech.giga_ai_agent.integration.api;

import io.vavr.control.Either;
import java.util.List;
import pro.ra_tech.giga_ai_agent.failure.AppFailure;
import pro.ra_tech.giga_ai_agent.integration.rest.cloud_ru.model.CloudRuEmbeddingModel;
import pro.ra_tech.giga_ai_agent.integration.rest.cloud_ru.model.CloudRuEmbeddingResult;

public interface CloudRuService {
    Either<AppFailure, List<List<Double>>> createEmbeddings(List<String> input, CloudRuEmbeddingModel model);

    Either<AppFailure, CloudRuEmbeddingResult> getEmbedding(String input, CloudRuEmbeddingModel model);
}
