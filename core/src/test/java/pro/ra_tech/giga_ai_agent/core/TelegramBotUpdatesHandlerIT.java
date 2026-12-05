package pro.ra_tech.giga_ai_agent.core;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static pro.ra_tech.giga_ai_agent.integration.rest.telegram.model.TelegramChatType.PRIVATE;

import io.vavr.control.Either;
import java.util.List;
import java.util.concurrent.LinkedBlockingDeque;
import lombok.val;
import org.junit.jupiter.api.Test;
import pro.ra_tech.giga_ai_agent.database.repos.api.EmbeddingRepository;
import pro.ra_tech.giga_ai_agent.database.repos.api.SourceRepository;
import pro.ra_tech.giga_ai_agent.domain.api.EmbeddingService;
import pro.ra_tech.giga_ai_agent.domain.impl.TelegramBotUpdatesHandler;
import pro.ra_tech.giga_ai_agent.domain.model.EmbeddingResult;
import pro.ra_tech.giga_ai_agent.integration.api.GigaChatService;
import pro.ra_tech.giga_ai_agent.integration.api.TelegramBotService;
import pro.ra_tech.giga_ai_agent.integration.rest.giga.model.AiModelAnswerResponse;
import pro.ra_tech.giga_ai_agent.integration.rest.giga.model.AiModelType;
import pro.ra_tech.giga_ai_agent.integration.rest.giga.model.AiModelUsage;
import pro.ra_tech.giga_ai_agent.integration.rest.giga.model.GetBalanceResponse;
import pro.ra_tech.giga_ai_agent.integration.rest.telegram.model.BotUpdate;
import pro.ra_tech.giga_ai_agent.integration.rest.telegram.model.TelegramChat;
import pro.ra_tech.giga_ai_agent.integration.rest.telegram.model.TelegramMessage;
import pro.ra_tech.giga_ai_agent.integration.rest.telegram.model.TelegramUser;

class TelegramBotUpdatesHandlerIT {
    @Test
    void shouldEmbedQueryViaActiveProviderAndAnswerViaGiga() throws InterruptedException {
        val queue = new LinkedBlockingDeque<BotUpdate>();
        val botService = mock(TelegramBotService.class);
        val gigaService = mock(GigaChatService.class);
        val embeddingRepo = mock(EmbeddingRepository.class);
        val activeEmbeddingService = mock(EmbeddingService.class);
        val sourceRepo = mock(SourceRepository.class);

        val botUser = mock(TelegramUser.class);
        when(botUser.userName()).thenReturn("bot");
        when(botService.getMe()).thenReturn(Either.right(botUser));
        when(botService.sendMessage(anyLong(), anyString(), any(), any())).thenReturn(Either.right(null));

        when(activeEmbeddingService.getEmbedding("prompt"))
                .thenReturn(Either.right(new EmbeddingResult(List.of(0.5), 1)));
        when(embeddingRepo.vectorSearch(any())).thenReturn(Either.right(List.of()));

        val answer = mock(AiModelAnswerResponse.class);
        when(answer.choices()).thenReturn(List.of());
        when(answer.usage()).thenReturn(new AiModelUsage(1, 1, 0, 2));
        when(gigaService.askModel(anyString(), any(), anyString(), anyString(), any(), any()))
                .thenReturn(Either.right(answer));
        val balance = mock(GetBalanceResponse.class);
        when(balance.balance()).thenReturn(List.of());
        when(gigaService.getBalance(any())).thenReturn(Either.right(balance));

        val chat = mock(TelegramChat.class);
        when(chat.type()).thenReturn(PRIVATE);
        when(chat.id()).thenReturn(1L);
        val message = mock(TelegramMessage.class);
        when(message.chat()).thenReturn(chat);
        when(message.text()).thenReturn("prompt");
        when(message.messageId()).thenReturn(1);
        when(message.from()).thenReturn(botUser);
        val update = mock(BotUpdate.class);
        when(update.message()).thenReturn(message);
        when(update.user()).thenReturn(botUser);

        val handler = new TelegramBotUpdatesHandler(
                queue,
                botService,
                gigaService,
                AiModelType.GIGA_CHAT_2_MAX,
                embeddingRepo,
                activeEmbeddingService,
                sourceRepo,
                "base");

        val thread = new Thread(handler);
        thread.start();
        queue.put(update);

        verify(activeEmbeddingService, timeout(5000)).getEmbedding("prompt");
        verify(gigaService, timeout(5000))
                .askModel(anyString(), eq(AiModelType.GIGA_CHAT_2_MAX), eq("base"), eq("prompt"), eq("bot"), any());

        thread.interrupt();
        thread.join(5000);
    }
}
