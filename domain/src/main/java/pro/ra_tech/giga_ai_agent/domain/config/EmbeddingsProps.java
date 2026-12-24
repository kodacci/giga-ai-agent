package pro.ra_tech.giga_ai_agent.domain.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("app.embeddings")
public record EmbeddingsProps(@DefaultValue("giga") EmbeddingProvider provider) {
    public enum EmbeddingProvider {
        GIGA,
        CLOUD_RU
    }
}
