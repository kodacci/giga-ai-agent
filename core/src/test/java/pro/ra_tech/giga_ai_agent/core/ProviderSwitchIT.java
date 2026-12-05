package pro.ra_tech.giga_ai_agent.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockserver.model.HttpRequest.request;
import static org.mockserver.model.HttpResponse.response;

import java.util.Collections;
import java.util.List;
import lombok.val;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockserver.integration.ClientAndServer;
import org.mockserver.junit.jupiter.MockServerExtension;
import org.mockserver.junit.jupiter.MockServerSettings;
import org.mockserver.model.Header;
import org.mockserver.model.JsonBody;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import pro.ra_tech.giga_ai_agent.core.util.Constants;
import pro.ra_tech.giga_ai_agent.database.repos.api.EmbeddingRepository;
import pro.ra_tech.giga_ai_agent.database.repos.api.SourceRepository;
import pro.ra_tech.giga_ai_agent.database.repos.model.CreateEmbeddingData;
import pro.ra_tech.giga_ai_agent.database.repos.model.CreateSourceData;
import pro.ra_tech.giga_ai_agent.database.repos.model.EmbeddingModel;
import pro.ra_tech.giga_ai_agent.domain.api.EmbeddingService;
import pro.ra_tech.giga_ai_agent.domain.api.EmbeddingsRecalculationService;
import pro.ra_tech.giga_ai_agent.domain.impl.CloudRuEmbeddingService;
import pro.ra_tech.giga_ai_agent.domain.impl.CloudRuEmbeddingsRecalculationService;
import pro.ra_tech.giga_ai_agent.domain.impl.GigaEmbeddingService;

@ExtendWith(MockServerExtension.class)
@MockServerSettings(ports = 10037)
@TestPropertySource(properties = {"app.embeddings.provider=cloud-ru", "mockServerPort=10037"})
class ProviderSwitchIT extends AbstractApiIT {
    private static final String MODEL = "ai-sage/Giga-Embeddings-instruct-3B";

    @Container
    private static final PostgreSQLContainer pgContainer = new PostgreSQLContainer(
                    DockerImageName.parse(Constants.PG_VECTOR_DOCKER_IMAGE_NAME))
            .withDatabaseName("giga_ai_agent")
            .withUsername("test")
            .withPassword("test")
            .withInitScript("init-db.sql")
            .withExposedPorts(Constants.PG_VECTOR_DOCKER_PORT);

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", pgContainer::getJdbcUrl);
    }

    static {
        Startables.deepStart(pgContainer).join();
    }

    @Autowired
    @Qualifier("activeEmbeddingService")
    private EmbeddingService activeEmbeddingService;

    @Autowired
    @Qualifier("gigaEmbeddingService")
    private EmbeddingService gigaEmbeddingService;

    @Autowired
    @Qualifier("cloudRuEmbeddingService")
    private EmbeddingService cloudRuEmbeddingService;

    @Autowired
    private EmbeddingsRecalculationService recalculationService;

    @Autowired
    private SourceRepository sourceRepo;

    @Autowired
    private EmbeddingRepository embeddingRepo;

    @Autowired
    private JdbcClient jdbc;

    @BeforeEach
    void beforeEach() {
        jdbc.sql("DELETE FROM embeddings").update();
    }

    @Test
    void shouldRouteActiveProviderAndRecalculationToCloudRu() {
        assertThat(activeEmbeddingService).isSameAs(cloudRuEmbeddingService);
        assertThat(activeEmbeddingService).isInstanceOf(CloudRuEmbeddingService.class);
        assertThat(recalculationService).isInstanceOf(CloudRuEmbeddingsRecalculationService.class);
        // raw V1 endpoint stays bound to Giga regardless of the switch
        assertThat(gigaEmbeddingService).isInstanceOf(GigaEmbeddingService.class);
    }

    @Test
    void shouldIngestThroughActiveCloudRuProvider(ClientAndServer mockServerClient) {
        val sourceId = sourceRepo
                .create(new CreateSourceData("switch", "desc", List.of(), null))
                .get()
                .id();
        val vector = String.join(",", Collections.nCopies(2048, "0.5"));
        val body = "{\"object\":\"list\",\"model\":\"" + MODEL + "\",\"data\":[{\"object\":\"embedding\",\"index\":0,"
                + "\"embedding\":[" + vector + "]}],\"usage\":{\"prompt_tokens\":10,\"total_tokens\":10}}";
        mockServerClient
                .when(request()
                        .withMethod("POST")
                        .withPath("/embeddings")
                        .withHeader(Header.header("Authorization", "Bearer test-key"))
                        .withBody(JsonBody.json("{\"model\":\"" + MODEL + "\",\"input\":[\"text\"]}")))
                .respond(response().withStatusCode(200).withBody(body));

        val result = activeEmbeddingService.createEmbedding("text", sourceId);

        assertThat(result.isRight()).isTrue();
        val model = jdbc.sql("SELECT model FROM embeddings").query().singleRow().get("model");
        assertThat(model).isEqualTo(EmbeddingModel.CLOUD_RU_GIGA_EMBEDDINGS_INSTRUCT_3B.toString());
    }

    @Test
    void shouldRecalculateThroughCloudRuProvider(ClientAndServer mockServerClient) {
        val sourceId = sourceRepo
                .create(new CreateSourceData("recalc", "desc", List.of(), null))
                .get()
                .id();
        val id = embeddingRepo
                .createEmbedding(new CreateEmbeddingData(
                        sourceId, Collections.nCopies(2048, 0.5), "recalc-text", EmbeddingModel.GIGA_EMBEDDINGS_GIGA_R))
                .get()
                .id();

        val vector = String.join(",", Collections.nCopies(2048, "0.7"));
        val body = "{\"object\":\"list\",\"model\":\"" + MODEL + "\",\"data\":[{\"object\":\"embedding\",\"index\":0,"
                + "\"embedding\":[" + vector + "]}],\"usage\":{\"prompt_tokens\":10,\"total_tokens\":10}}";
        mockServerClient
                .when(request()
                        .withMethod("POST")
                        .withPath("/embeddings")
                        .withHeader(Header.header("Authorization", "Bearer test-key"))
                        .withBody(JsonBody.json("{\"model\":\"" + MODEL + "\",\"input\":\"recalc-text\"}")))
                .respond(response().withStatusCode(200).withBody(body));

        val result = recalculationService.recalculateEmbedding(id);

        assertThat(result.isRight()).isTrue();
        val model = jdbc.sql("SELECT model FROM embeddings WHERE id = :id")
                .param("id", id)
                .query()
                .singleRow()
                .get("model");
        assertThat(model).isEqualTo(EmbeddingModel.CLOUD_RU_GIGA_EMBEDDINGS_INSTRUCT_3B.toString());
    }
}
