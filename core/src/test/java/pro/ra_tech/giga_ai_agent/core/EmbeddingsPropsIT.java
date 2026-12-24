package pro.ra_tech.giga_ai_agent.core;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import pro.ra_tech.giga_ai_agent.domain.config.EmbeddingsProps;
import pro.ra_tech.giga_ai_agent.domain.config.EmbeddingsProps.EmbeddingProvider;

class EmbeddingsPropsIT {
    private final ApplicationContextRunner runner =
            new ApplicationContextRunner().withUserConfiguration(PropsConfig.class);

    @Test
    void shouldDefaultToGiga() {
        runner.run(ctx -> {
            assertThat(ctx).hasNotFailed();
            assertThat(ctx.getBean(EmbeddingsProps.class).provider()).isEqualTo(EmbeddingProvider.GIGA);
        });
    }

    @Test
    void shouldSelectCloudRuFromProperty() {
        runner.withPropertyValues("app.embeddings.provider=cloud-ru").run(ctx -> {
            assertThat(ctx).hasNotFailed();
            assertThat(ctx.getBean(EmbeddingsProps.class).provider()).isEqualTo(EmbeddingProvider.CLOUD_RU);
        });
    }

    @Test
    void shouldFailOnUnsupportedProvider() {
        runner.withPropertyValues("app.embeddings.provider=unsupported")
                .run(ctx -> assertThat(ctx).hasFailed());
    }

    @EnableConfigurationProperties(EmbeddingsProps.class)
    static class PropsConfig {}
}
