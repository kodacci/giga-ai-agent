package pro.ra_tech.giga_ai_agent.integration.rest.cloud_ru.model;

import java.util.List;

public record CloudRuEmbeddingResult(List<Double> vector, int tokensUsage) {}
