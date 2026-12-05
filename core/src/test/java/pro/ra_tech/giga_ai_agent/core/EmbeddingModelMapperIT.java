package pro.ra_tech.giga_ai_agent.core;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import pro.ra_tech.giga_ai_agent.database.repos.model.EmbeddingModel;
import pro.ra_tech.giga_ai_agent.domain.impl.EmbeddingModelMapper;
import pro.ra_tech.giga_ai_agent.integration.rest.cloud_ru.model.CloudRuEmbeddingModel;
import pro.ra_tech.giga_ai_agent.integration.rest.giga.model.GigaEmbeddingModel;

class EmbeddingModelMapperIT {
    @Test
    void shouldMapEveryGigaModel() {
        assertThat(EmbeddingModelMapper.toDbModel(GigaEmbeddingModel.EMBEDDINGS))
                .isEqualTo(EmbeddingModel.GIGA_EMBEDDINGS);
        assertThat(EmbeddingModelMapper.toDbModel(GigaEmbeddingModel.EMBEDDINGS_2))
                .isEqualTo(EmbeddingModel.GIGA_EMBEDDINGS2);
        assertThat(EmbeddingModelMapper.toDbModel(GigaEmbeddingModel.EMBEDDINGS_GIGA_R))
                .isEqualTo(EmbeddingModel.GIGA_EMBEDDINGS_GIGA_R);
        assertThat(EmbeddingModelMapper.toDbModel(GigaEmbeddingModel.GIGA_EMBEDDINGS_3B_2025_09))
                .isEqualTo(EmbeddingModel.GIGA_EMBEDDINGS_3B_2025_09);
        assertThat(GigaEmbeddingModel.values()).hasSize(4);
    }

    @Test
    void shouldMapEveryCloudRuModel() {
        assertThat(EmbeddingModelMapper.toDbModel(CloudRuEmbeddingModel.QWEN3_EMBEDDING_0_6B))
                .isEqualTo(EmbeddingModel.CLOUD_RU_QWEN3_EMBEDDING_0_6B);
        assertThat(EmbeddingModelMapper.toDbModel(CloudRuEmbeddingModel.QWEN3_VL_EMBEDDING_2B))
                .isEqualTo(EmbeddingModel.CLOUD_RU_QWEN3_VL_EMBEDDING_2B);
        assertThat(EmbeddingModelMapper.toDbModel(CloudRuEmbeddingModel.QWEN3_VL_EMBEDDING_8B))
                .isEqualTo(EmbeddingModel.CLOUD_RU_QWEN3_VL_EMBEDDING_8B);
        assertThat(EmbeddingModelMapper.toDbModel(CloudRuEmbeddingModel.BGE_M3))
                .isEqualTo(EmbeddingModel.CLOUD_RU_BGE_M3);
        assertThat(EmbeddingModelMapper.toDbModel(CloudRuEmbeddingModel.GIGA_EMBEDDINGS_INSTRUCT_3B))
                .isEqualTo(EmbeddingModel.CLOUD_RU_GIGA_EMBEDDINGS_INSTRUCT_3B);
        assertThat(EmbeddingModelMapper.toDbModel(CloudRuEmbeddingModel.GIGA_EMBEDDINGS_INSTRUCT_480M))
                .isEqualTo(EmbeddingModel.CLOUD_RU_GIGA_EMBEDDINGS_INSTRUCT_480M);
        assertThat(CloudRuEmbeddingModel.values()).hasSize(6);
    }
}
