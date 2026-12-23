# Proposal

## Why

Document ingestion and retrieval query embedding are hardcoded to the GigaChat provider: the chunk handler, Pdf/Txt services, Telegram handler, and RAG search all wire `gigaEmbeddingService` / `gigaService` by name. The cloud.ru embedding service (`CloudRuEmbeddingService`) exists but its write paths are stubs, so cloud.ru models cannot actually be used to embed documents. We want a deployment to run ingestion and retrieval on cloud.ru `GIGA_EMBEDDINGS_INSTRUCT_3B` (2048-dim, confirmed against the test env) instead of Giga, selected by configuration.

## What Changes

- Add a deployment-wide embedding provider switch (`app.embeddings.provider`, values `giga` | `cloud-ru`, default `giga`) that selects the active embedding provider for ingestion, retrieval query embedding, and recalculation.
- Implement the `CloudRuEmbeddingService` write paths (batched `createEmbeddings`, single `createEmbedding` with persistence, failure mapping, token logging) so cloud.ru can embed documents; remove the no-op `createEmbeddings(DocumentData)` override so the real base implementation runs.
- Route the two retrieval query-embedding steps (Telegram `TelegramBotUpdatesHandler`, core `giga/AiModelServiceImpl.askWithEmbeddings`) through the active provider instead of hardcoded `gigaService`. RAG **answer generation** (`askModel`) stays on Giga — embeddings and chat are independent.
- Register `CloudRuEmbeddingsRecalculationService` and make recalculation provider selection follow the same switch (currently only the Giga recalculation service is registered).
- Record the producing `EmbeddingModel` on embedding insert (today only recalculation's `updateVector` sets `model`; ingestion rows leave it NULL).
- **BREAKING** Liquibase migration: null out existing `embeddings.vector_data` and retype the column `vector(2560)` -> `vector(2048)` to fit instruct-3B. Existing vectors are discarded and must be rebuilt via the recalculation flow (repo precedent: changeSet 13).
- Add a cloud.ru embedding batch-size property to bound input arrays per request.
- Out of scope (deferred to a separate change): instruct query/document prefixes and any role-aware embedding interface. This change preserves today's raw-text semantics on both query and document sides. The provider-specific raw V1/V2 `/embeddings` endpoints keep their explicit provider beans.

## Capabilities

### New Capabilities
- `embedding-provider`: configuration-driven selection of the AI provider that produces embeddings for document ingestion, retrieval queries, and recalculation, including recording the producing model on stored embeddings and keeping query/document embedding consistent within a deployment.

### Modified Capabilities
<!-- No existing specs (openspec list --specs is empty); no requirement changes to existing capabilities. -->

## Impact

- **domain**: `DomainConfig` (active-provider + recalculation bean wiring), `CloudRuEmbeddingService` (implement write paths), `BaseEmbeddingService` / `GigaEmbeddingService` (carry producing model into `CreateEmbeddingData`), `PdfServiceImpl` / `TxtServiceImpl` (inject active provider), `TelegramBotUpdatesHandler` (query embedding via active provider), `GigaEmbeddingRecalculationService` / `CloudRuEmbeddingsRecalculationService` (conditional registration).
- **core**: `giga/AiModelServiceImpl.askWithEmbeddings` query-embedding step routed through active provider; raw V1/V2 endpoints unchanged.
- **database**: `CreateEmbeddingData` gains a model field; `EmbeddingRepositoryImpl.insert` writes `model`.
- **db-migrate**: new changelog nulling vectors and retyping `vector_data` to `vector(2048)` (auto-included via `includeAll`).
- **integration**: `CloudRuProps` gains an embedding batch-size property.
- **config**: `application-prod.yaml` binds `app.embeddings.provider: ${EMBEDDINGS_PROVIDER:giga}` (provider settable via the `EMBEDDINGS_PROVIDER` env var) plus a cloud.ru batch-size env var; `application-test.yaml` / MockServer fixtures for cloud.ru embedding write paths.
- **dependencies**: no new libraries; reuses existing `openai-java` `OpenAIClient`, Vavr, pgvector, Liquibase.
