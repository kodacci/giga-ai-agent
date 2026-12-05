package pro.ra_tech.giga_ai_agent.domain.impl;

import pro.ra_tech.giga_ai_agent.database.repos.model.EmbeddingModel;
import pro.ra_tech.giga_ai_agent.integration.rest.cloud_ru.model.CloudRuEmbeddingModel;
import pro.ra_tech.giga_ai_agent.integration.rest.giga.model.GigaEmbeddingModel;

public final class EmbeddingModelMapper {
    private EmbeddingModelMapper() {}

    public static EmbeddingModel toDbModel(GigaEmbeddingModel model) {
        return switch (model) {
            case EMBEDDINGS -> EmbeddingModel.GIGA_EMBEDDINGS;
            case EMBEDDINGS_2 -> EmbeddingModel.GIGA_EMBEDDINGS2;
            case EMBEDDINGS_GIGA_R -> EmbeddingModel.GIGA_EMBEDDINGS_GIGA_R;
            case GIGA_EMBEDDINGS_3B_2025_09 -> EmbeddingModel.GIGA_EMBEDDINGS_3B_2025_09;
        };
    }

    public static EmbeddingModel toDbModel(CloudRuEmbeddingModel model) {
        return switch (model) {
            case QWEN3_EMBEDDING_0_6B -> EmbeddingModel.CLOUD_RU_QWEN3_EMBEDDING_0_6B;
            case QWEN3_VL_EMBEDDING_2B -> EmbeddingModel.CLOUD_RU_QWEN3_VL_EMBEDDING_2B;
            case QWEN3_VL_EMBEDDING_8B -> EmbeddingModel.CLOUD_RU_QWEN3_VL_EMBEDDING_8B;
            case BGE_M3 -> EmbeddingModel.CLOUD_RU_BGE_M3;
            case GIGA_EMBEDDINGS_INSTRUCT_3B -> EmbeddingModel.CLOUD_RU_GIGA_EMBEDDINGS_INSTRUCT_3B;
            case GIGA_EMBEDDINGS_INSTRUCT_480M -> EmbeddingModel.CLOUD_RU_GIGA_EMBEDDINGS_INSTRUCT_480M;
        };
    }
}
