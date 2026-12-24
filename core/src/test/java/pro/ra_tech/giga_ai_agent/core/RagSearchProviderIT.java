package pro.ra_tech.giga_ai_agent.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockserver.model.HttpRequest.request;
import static org.mockserver.model.HttpResponse.response;

import java.util.Collections;
import java.util.List;
import java.util.UUID;
import lombok.val;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockserver.integration.ClientAndServer;
import org.mockserver.junit.jupiter.MockServerExtension;
import org.mockserver.junit.jupiter.MockServerSettings;
import org.mockserver.model.Header;
import org.mockserver.model.JsonBody;
import org.mockserver.verify.VerificationTimes;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import pro.ra_tech.giga_ai_agent.core.controllers.ai_model.v1.dto.AskAiModelRequest;
import pro.ra_tech.giga_ai_agent.core.controllers.ai_model.v1.dto.AskAiModelResponse;
import pro.ra_tech.giga_ai_agent.core.util.Constants;
import pro.ra_tech.giga_ai_agent.core.util.TestUtils;
import pro.ra_tech.giga_ai_agent.database.repos.api.EmbeddingRepository;
import pro.ra_tech.giga_ai_agent.database.repos.api.SourceRepository;
import pro.ra_tech.giga_ai_agent.database.repos.model.CreateEmbeddingData;
import pro.ra_tech.giga_ai_agent.database.repos.model.CreateSourceData;
import pro.ra_tech.giga_ai_agent.database.repos.model.EmbeddingModel;
import pro.ra_tech.giga_ai_agent.integration.api.GigaAuthService;
import pro.ra_tech.giga_ai_agent.integration.rest.giga.model.AiModelType;

@ExtendWith(MockServerExtension.class)
@MockServerSettings(ports = 10036)
@TestPropertySource(properties = {"app.embeddings.provider=cloud-ru", "mockServerPort=10036"})
class RagSearchProviderIT extends AbstractApiIT {
    private static final String MODEL = "ai-sage/Giga-Embeddings-instruct-3B";
    private static final String PROMPT = "Зачем нужен язык программирования Java?";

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
    private EmbeddingRepository embeddingRepo;

    @Autowired
    private SourceRepository sourceRepo;

    @Autowired
    private GigaAuthService authService;

    @Autowired
    private JdbcClient jdbc;

    @BeforeEach
    void beforeEach() {
        jdbc.sql("DELETE FROM embeddings").update();
    }

    @Test
    void shouldEmbedQueryViaCloudRuAndAnswerViaGiga(@Autowired RestTestClient rest, ClientAndServer mockServerClient) {
        val sourceId = sourceRepo
                .create(new CreateSourceData("rag", "desc", List.of(), null))
                .get()
                .id();
        val vector = String.join(",", Collections.nCopies(2048, "0.5"));
        embeddingRepo.createEmbedding(new CreateEmbeddingData(
                sourceId,
                Collections.nCopies(2048, 0.5),
                "Java context",
                EmbeddingModel.CLOUD_RU_GIGA_EMBEDDINGS_INSTRUCT_3B));

        val cloudRuBody = "{\"object\":\"list\",\"model\":\"" + MODEL + "\",\"data\":[{\"object\":\"embedding\","
                + "\"index\":0,\"embedding\":[" + vector + "]}],\"usage\":{\"prompt_tokens\":10,\"total_tokens\":10}}";
        mockServerClient
                .when(request()
                        .withMethod("POST")
                        .withPath("/embeddings")
                        .withHeader(Header.header("Authorization", "Bearer test-key"))
                        .withBody(JsonBody.json("{\"model\":\"" + MODEL + "\",\"input\":\"" + PROMPT + "\"}")))
                .respond(response().withStatusCode(200).withBody(cloudRuBody));

        TestUtils.setupGigaApiAuth(mockServerClient);
        mockServerClient
                .when(request().withMethod("POST").withPath("/api/v1/chat/completions"))
                .respond(response()
                        .withStatusCode(200)
                        .withContentType(org.mockserver.model.MediaType.APPLICATION_JSON)
                        .withBody(TestUtils.readResourceFileAsString("mockserver/ai-agent/completions-response.json")));
        TestUtils.setupAwaitilityAndGigaAuth(authService);

        rest.post()
                .uri("/api/v1/ai-agent/ask")
                .accept(MediaType.APPLICATION_JSON)
                .header("RqUID", UUID.randomUUID().toString())
                .body(new AskAiModelRequest(AiModelType.GIGA_CHAT_2_MAX, PROMPT, List.of(), true))
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(AskAiModelResponse.class)
                .consumeWith(result -> {
                    val body = result.getResponseBody();
                    assertThat(body).isNotNull();
                    assertThat(body.messages()).isEqualTo(List.of("Чтобы писать программы"));
                });

        mockServerClient.verify(request().withMethod("POST").withPath("/embeddings"), VerificationTimes.once());
    }
}
