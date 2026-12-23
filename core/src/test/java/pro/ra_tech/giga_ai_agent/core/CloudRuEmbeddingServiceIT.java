package pro.ra_tech.giga_ai_agent.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockserver.model.HttpRequest.request;
import static org.mockserver.model.HttpResponse.response;

import com.pgvector.PGvector;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import lombok.val;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockserver.integration.ClientAndServer;
import org.mockserver.junit.jupiter.MockServerExtension;
import org.mockserver.junit.jupiter.MockServerSettings;
import org.mockserver.model.Header;
import org.mockserver.model.HttpRequest;
import org.mockserver.model.JsonBody;
import org.mockserver.model.RegexBody;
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
import pro.ra_tech.giga_ai_agent.database.repos.api.SourceRepository;
import pro.ra_tech.giga_ai_agent.database.repos.model.CreateSourceData;
import pro.ra_tech.giga_ai_agent.database.repos.model.EmbeddingModel;
import pro.ra_tech.giga_ai_agent.domain.api.EmbeddingService;
import pro.ra_tech.giga_ai_agent.domain.model.DocumentData;

@Slf4j
@ExtendWith(MockServerExtension.class)
@MockServerSettings(ports = 10037)
@TestPropertySource(properties = "mockServerPort=10037")
class CloudRuEmbeddingServiceIT extends AbstractApiIT {
    private static final String MODEL = "ai-sage/Giga-Embeddings-instruct-3B";
    private static final int DIMENSIONS = 2048;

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
    @Qualifier("cloudRuEmbeddingService")
    private EmbeddingService cloudRuEmbeddingService;

    @Autowired
    private SourceRepository sourceRepo;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private MeterRegistry meterRegistry;

    @BeforeEach
    void beforeEach() {
        jdbc.sql("DELETE FROM embeddings").update();
    }

    private static HttpRequest embeddingsRequest(List<String> input) {
        val inputJson = input.stream().map(s -> "\"" + s + "\"").collect(Collectors.joining(","));
        val body = "{\"model\":\"" + MODEL + "\",\"input\":[" + inputJson + "]}";
        return embeddingsRequestWithBody(body);
    }

    private static HttpRequest embeddingsRequest(String input) {
        return embeddingsRequestWithBody("{\"model\":\"" + MODEL + "\",\"input\":\"" + input + "\"}");
    }

    private static HttpRequest embeddingsRequestWithBody(String body) {
        return request()
                .withMethod("POST")
                .withPath("/embeddings")
                .withHeader(Header.header("Authorization", "Bearer test-key"))
                .withBody(JsonBody.json(body));
    }

    private static HttpRequest embeddingsRequestContaining(String marker) {
        return request()
                .withMethod("POST")
                .withPath("/embeddings")
                .withHeader(Header.header("Authorization", "Bearer test-key"))
                .withBody(new RegexBody("(?s).*\"" + marker + "\".*"));
    }

    private static String embeddingsResponse(int count) {
        val vector = String.join(",", Collections.nCopies(DIMENSIONS, "0.5"));
        val data = IntStream.range(0, count)
                .mapToObj(i -> "{\"object\":\"embedding\",\"index\":" + i + ",\"embedding\":[" + vector + "]}")
                .collect(Collectors.joining(","));
        return "{\"object\":\"list\",\"model\":\"" + MODEL + "\",\"data\":[" + data + "],\"usage\":{\"prompt_tokens\":"
                + (count * 10) + ",\"total_tokens\":" + (count * 10) + "}}";
    }

    private List<String> storedModels() {
        return jdbc.sql("SELECT model FROM embeddings").query().listOfRows().stream()
                .map(row -> String.valueOf(row.get("model")))
                .toList();
    }

    @Test
    void shouldPersistBatchIngestionWithModel(ClientAndServer mockServerClient) {
        mockServerClient
                .when(embeddingsRequest(List.of("chunk1", "chunk2")))
                .respond(response().withStatusCode(200).withBody(embeddingsResponse(2)));

        val result = cloudRuEmbeddingService.createEmbeddings(
                new DocumentData("cloud-ru-source", "desc", List.of("tag"), List.of("chunk1", "chunk2")));

        assertThat(result.isRight()).isTrue();
        assertThat(result.get()).isEqualTo(2);
        assertThat(storedModels())
                .hasSize(2)
                .allMatch(m -> m.equals(EmbeddingModel.CLOUD_RU_GIGA_EMBEDDINGS_INSTRUCT_3B.toString()));
    }

    @Test
    void shouldBatchRequestsByMaxCount(ClientAndServer mockServerClient) {
        mockServerClient
                .when(embeddingsRequestContaining("c3"))
                .respond(response().withStatusCode(200).withBody(embeddingsResponse(3)));
        mockServerClient
                .when(embeddingsRequestContaining("c4"))
                .respond(response().withStatusCode(200).withBody(embeddingsResponse(1)));

        val result = cloudRuEmbeddingService.createEmbeddings(
                new DocumentData("batched", "desc", List.of("tag"), List.of("c1", "c2", "c3", "c4")));

        assertThat(result.isRight()).isTrue();
        assertThat(result.get()).isEqualTo(4);
        assertThat(storedModels()).hasSize(4);
    }

    @Test
    @SneakyThrows
    void shouldPersistSingleEmbeddingWithModel(ClientAndServer mockServerClient) {
        val sourceId = sourceRepo
                .create(new CreateSourceData("single", "desc", List.of(), null))
                .get()
                .id();
        mockServerClient
                .when(embeddingsRequest("text"))
                .respond(response().withStatusCode(200).withBody(embeddingsResponse(1)));

        val result = cloudRuEmbeddingService.createEmbedding("text", sourceId);

        assertThat(result.isRight()).isTrue();
        val row = jdbc.sql("SELECT model, vector_data FROM embeddings").query().singleRow();
        assertThat(row.get("model")).isEqualTo(EmbeddingModel.CLOUD_RU_GIGA_EMBEDDINGS_INSTRUCT_3B.toString());
        val vector = new PGvector();
        vector.setValue(String.valueOf(row.get("vector_data")));
        assertThat(vector.toArray()).hasSize(DIMENSIONS);
    }

    @Test
    void shouldSurfaceFailureWhenProviderErrors(ClientAndServer mockServerClient) {
        val sourceId = sourceRepo
                .create(new CreateSourceData("err", "desc", List.of(), null))
                .get()
                .id();
        mockServerClient
                .when(embeddingsRequest("boom"))
                .respond(response().withStatusCode(400).withBody("{\"error\":\"bad request\"}"));

        val errorCounter = meterRegistry
                .find("integration.status.4xx")
                .tag("integration.service", "cloud-ru")
                .tag("integration.method", "get-embedding")
                .counter();
        val callTimer = meterRegistry
                .find("integration.call")
                .tag("integration.service", "cloud-ru")
                .tag("integration.method", "get-embedding")
                .timer();
        assertThat(errorCounter).isNotNull();
        assertThat(callTimer).isNotNull();
        val errorsBefore = errorCounter.count();
        val callsBefore = callTimer.count();

        val result = cloudRuEmbeddingService.createEmbedding("boom", sourceId);

        assertThat(result.isLeft()).isTrue();
        assertThat(storedModels()).isEmpty();
        assertThat(errorCounter.count()).isEqualTo(errorsBefore + 1);
        assertThat(callTimer.count()).isEqualTo(callsBefore + 1);
    }
}
