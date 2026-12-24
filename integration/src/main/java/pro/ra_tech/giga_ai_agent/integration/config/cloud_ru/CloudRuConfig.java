package pro.ra_tech.giga_ai_agent.integration.config.cloud_ru;

import com.openai.client.OpenAIClient;
import com.openai.client.okhttp.OpenAIOkHttpClient;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import pro.ra_tech.giga_ai_agent.integration.api.CloudRuService;
import pro.ra_tech.giga_ai_agent.integration.config.BaseIntegrationConfig;
import pro.ra_tech.giga_ai_agent.integration.impl.CloudRuServiceImpl;

@Configuration
@EnableConfigurationProperties(CloudRuProps.class)
public class CloudRuConfig extends BaseIntegrationConfig {
    private static final String CLOUD_RU_SERVICE = "cloud-ru";
    private static final String CLOUD_RU_CREATE_EMBEDDINGS = "create-embeddings";
    private static final String CLOUD_RU_GET_EMBEDDING = "get-embedding";

    @Bean("cloudRuClient")
    public OpenAIClient openAIClient(CloudRuProps props) {
        return new OpenAIOkHttpClient.Builder()
                .baseUrl(props.modelApiBaseUrl())
                .apiKey(props.modelApiKey())
                .build();
    }

    @Bean
    public CloudRuService cloudRuService(OpenAIClient cloudRuClient, MeterRegistry registry) {
        return new CloudRuServiceImpl(
                cloudRuClient,
                buildTimer(registry, CLOUD_RU_SERVICE, CLOUD_RU_CREATE_EMBEDDINGS),
                buildCounter(registry, ErrorCounterType.STATUS_4XX, CLOUD_RU_SERVICE, CLOUD_RU_CREATE_EMBEDDINGS),
                buildCounter(registry, ErrorCounterType.STATUS_5XX, CLOUD_RU_SERVICE, CLOUD_RU_CREATE_EMBEDDINGS),
                buildTimer(registry, CLOUD_RU_SERVICE, CLOUD_RU_GET_EMBEDDING),
                buildCounter(registry, ErrorCounterType.STATUS_4XX, CLOUD_RU_SERVICE, CLOUD_RU_GET_EMBEDDING),
                buildCounter(registry, ErrorCounterType.STATUS_5XX, CLOUD_RU_SERVICE, CLOUD_RU_GET_EMBEDDING));
    }
}
