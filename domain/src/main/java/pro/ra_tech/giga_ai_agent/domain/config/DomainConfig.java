package pro.ra_tech.giga_ai_agent.domain.config;

import com.openai.client.OpenAIClient;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.IntStream;
import lombok.val;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import pro.ra_tech.giga_ai_agent.database.repos.api.*;
import pro.ra_tech.giga_ai_agent.database.repos.impl.Transactional;
import pro.ra_tech.giga_ai_agent.domain.api.*;
import pro.ra_tech.giga_ai_agent.domain.impl.*;
import pro.ra_tech.giga_ai_agent.domain.impl.BalanceGaugeService;
import pro.ra_tech.giga_ai_agent.integration.api.*;
import pro.ra_tech.giga_ai_agent.integration.config.cloud_ru.CloudRuProps;
import pro.ra_tech.giga_ai_agent.integration.config.giga.GigaChatProps;
import pro.ra_tech.giga_ai_agent.integration.config.hfs.HfsProps;
import pro.ra_tech.giga_ai_agent.integration.rest.giga.model.AiModelType;
import pro.ra_tech.giga_ai_agent.integration.rest.giga.model.GigaEmbeddingModel;
import pro.ra_tech.giga_ai_agent.integration.rest.telegram.model.BotUpdate;

@Configuration
@EnableConfigurationProperties({TelegramBotProps.class, AiAgentProps.class, EmbeddingsProps.class})
@ComponentScan("pro.ra_tech.giga_ai_agent.domain.impl")
@EnableScheduling
public class DomainConfig {
    @Bean
    public TaskScheduler taskScheduler() {
        val scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("domain-task-scheduler-");
        scheduler.initialize();

        return scheduler;
    }

    @Bean
    public BlockingQueue<BotUpdate> botUpdatesQueue(TelegramBotProps props) {
        return new LinkedBlockingDeque<>(props.updatesQueueCapacity());
    }

    @Bean
    @ConditionalOnProperty(value = "app.telegram.bot.enabled", havingValue = "true", matchIfMissing = true)
    public TaskExecutor botListenerExecutor(TelegramListener listener) {
        val executor = new ThreadPoolTaskExecutor();
        executor.setMaxPoolSize(1);
        executor.setThreadNamePrefix("telegram-bot-listener-");
        executor.initialize();
        executor.execute(listener);

        return executor;
    }

    @Bean
    @ConditionalOnProperty(value = "app.telegram.bot.enabled", havingValue = "true", matchIfMissing = true)
    public TaskExecutor botUpdateHandlerExecutor(
            TelegramBotProps props,
            BlockingQueue<BotUpdate> botUpdatesQueue,
            TelegramBotService botService,
            GigaChatService gigaChatService,
            EmbeddingRepository embeddingRepository,
            @Qualifier("activeEmbeddingService") EmbeddingService activeEmbeddingService,
            SourceRepository sourceRepo,
            AiAgentProps aiAgentProps) {
        val executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(props.updatesHandlersCount());
        executor.setMaxPoolSize(props.updatesHandlersCount());
        executor.setThreadNamePrefix("telegram-bot-updates-handler-");
        executor.initialize();

        IntStream.range(0, props.updatesHandlersCount())
                .forEach(idx -> executor.execute(new TelegramBotUpdatesHandler(
                        botUpdatesQueue,
                        botService,
                        gigaChatService,
                        props.aiModelType(),
                        embeddingRepository,
                        activeEmbeddingService,
                        sourceRepo,
                        aiAgentProps.promptBase())));

        return executor;
    }

    @Bean("gigaEmbeddingService")
    public EmbeddingService embeddingService(
            GigaChatProps gigaProps,
            Transactional trx,
            TagRepository tagRepo,
            SourceRepository sourceRepo,
            EmbeddingRepository embeddingRepo,
            GigaChatService chatService) {
        return new GigaEmbeddingService(
                trx,
                tagRepo,
                sourceRepo,
                embeddingRepo,
                chatService,
                gigaProps.embeddingsInputsMaxCount(),
                gigaProps.embeddingsModel());
    }

    private AtomicLong buildBalanceGauge(MeterRegistry registry, String model, AtomicLong value) {
        Gauge.builder("giga.chat.balance", value, AtomicLong::get)
                .description("Giga Chat model balance")
                .tag("model", model)
                .register(registry);

        return value;
    }

    @Bean
    public BalanceGaugeService balanceGaugeService(MeterRegistry registry, GigaChatService gigaChatService) {
        val aiModelsBalances = Map.of(
                AiModelType.GIGA_CHAT.getBalanceName(),
                        buildBalanceGauge(registry, AiModelType.GIGA_CHAT.toString(), new AtomicLong(0)),
                AiModelType.GIGA_CHAT_PRO.getBalanceName(),
                        buildBalanceGauge(registry, AiModelType.GIGA_CHAT_PRO.toString(), new AtomicLong(0)),
                AiModelType.GIGA_CHAT_MAX.getBalanceName(),
                        buildBalanceGauge(registry, AiModelType.GIGA_CHAT_MAX.toString(), new AtomicLong(0)),
                AiModelType.GIGA_CHAT_ULTRA.getBalanceName(),
                        buildBalanceGauge(registry, AiModelType.GIGA_CHAT_ULTRA.toString(), new AtomicLong(0)),
                GigaEmbeddingModel.EMBEDDINGS.getBalanceName(),
                        buildBalanceGauge(registry, GigaEmbeddingModel.EMBEDDINGS.toString(), new AtomicLong(0)));

        return new BalanceGaugeService(gigaChatService, aiModelsBalances);
    }

    @Bean
    public FileServerService fileServerService(HfsProps props, HfsService hfs) {
        return new FileServerServiceImpl(hfs, props.baseFolder());
    }

    @Bean
    public TagService tagService(TagRepository tagRepository) {
        return new TagServiceImpl(tagRepository);
    }

    @Bean
    public KafkaDocProcessingTaskHandler docProcessingTaskHandler(
            HfsProps hfsProps,
            HfsService hfsService,
            PdfService pdfService,
            TxtService txtService,
            KafkaService kafkaService,
            DocProcessingTaskRepository taskRepo,
            @Qualifier("activeEmbeddingService") EmbeddingService activeEmbeddingService) {
        return new KafkaDocProcessingTaskHandlerImpl(
                hfsProps.baseFolder(),
                hfsService,
                pdfService,
                txtService,
                kafkaService,
                taskRepo,
                activeEmbeddingService);
    }

    @Bean
    public KafkaRecalculationTaskHandler recalculationTaskHandler(
            EmbeddingsRecalculationTaskRepository taskRepo, EmbeddingsRecalculationService recalculationService) {
        return new KafkaRecalculationTaskHandlerImpl(taskRepo, recalculationService);
    }

    @Bean("cloudRuEmbeddingService")
    public EmbeddingService cloudRuEmbeddingService(
            Transactional trx,
            TagRepository tagRepo,
            SourceRepository sourceRepo,
            EmbeddingRepository embeddingRepo,
            OpenAIClient client,
            CloudRuProps props) {
        return new CloudRuEmbeddingService(
                trx,
                tagRepo,
                sourceRepo,
                embeddingRepo,
                client,
                props.embeddingModel(),
                props.embeddingInputsMaxCount());
    }

    @Bean("activeEmbeddingService")
    @ConditionalOnProperty(name = "app.embeddings.provider", havingValue = "giga", matchIfMissing = true)
    public EmbeddingService activeGigaEmbeddingService(
            @Qualifier("gigaEmbeddingService") EmbeddingService gigaEmbeddingService) {
        return gigaEmbeddingService;
    }

    @Bean("activeEmbeddingService")
    @ConditionalOnProperty(name = "app.embeddings.provider", havingValue = "cloud-ru")
    public EmbeddingService activeCloudRuEmbeddingService(
            @Qualifier("cloudRuEmbeddingService") EmbeddingService cloudRuEmbeddingService) {
        return cloudRuEmbeddingService;
    }

    @Bean
    @ConditionalOnProperty(name = "app.embeddings.provider", havingValue = "giga", matchIfMissing = true)
    public EmbeddingsRecalculationService gigaEmbeddingsRecalculationService(
            EmbeddingsRecalculationTaskRepository taskRepo,
            EmbeddingRepository embeddingRepo,
            KafkaService kafkaService,
            GigaChatService gigaChatService,
            GigaChatProps gigaChatProps) {
        return new GigaEmbeddingRecalculationService(
                taskRepo, embeddingRepo, kafkaService, gigaChatService, gigaChatProps);
    }

    @Bean
    @ConditionalOnProperty(name = "app.embeddings.provider", havingValue = "cloud-ru")
    public EmbeddingsRecalculationService cloudRuEmbeddingsRecalculationService(
            EmbeddingsRecalculationTaskRepository taskRepo,
            EmbeddingRepository embeddingRepo,
            KafkaService kafkaService,
            OpenAIClient cloudRuClient,
            CloudRuProps cloudRuProps) {
        return new CloudRuEmbeddingsRecalculationService(
                taskRepo, embeddingRepo, kafkaService, cloudRuClient, cloudRuProps);
    }
}
