# Design

## Context

See `proposal.md` (Why) and `specs/embedding-provider/spec.md` (requirements). Current state that shapes the approach:

- `DomainConfig` wires two named `EmbeddingService` beans (`gigaEmbeddingService`, `cloudRuEmbeddingService`) and resolves injection points **by parameter name** (`EmbeddingService gigaEmbeddingService`). `PdfServiceImpl` / `TxtServiceImpl` are component-scanned `@Service` beans using the same by-name trick.
- Retrieval query embedding bypasses `EmbeddingService` entirely: `TelegramBotUpdatesHandler` and `core/giga/AiModelServiceImpl.askWithEmbeddings` call `gigaService.createEmbeddings(...)` (integration `GigaChatService`) then `vectorSearch`, then `gigaService.askModel(...)` for the answer.
- `CloudRuEmbeddingService` write paths are stubs; only `getEmbedding` is real. `BaseEmbeddingService.createEmbeddings(DocumentData)` is the real batch ingestion path and calls the abstract `createEmbeddings(List<String>)`.
- Recalculation: `GigaEmbeddingRecalculationService` is `@Service` (scanned); `CloudRuEmbeddingsRecalculationService` is unregistered. `recalculationTaskHandler` injects a single `EmbeddingsRecalculationService`.
- `CreateEmbeddingData` has no model field; `EmbeddingRepositoryImpl.insert` writes only `source_id, text_data, vector_data`. Model→DB-enum mappings already exist inside the two recalculation services.
- `embeddings.vector_data` is `vector(2560)`; instruct-3B emits 2048 (confirmed). `changelog-root.yaml` uses `includeAll`, so new changelog files are picked up automatically.
- Constraint: errors are values (`Either<AppFailure, T>`, Vavr); beans wired explicitly in `*Config`.

## Goals / Non-Goals

**Goals:**
- One configuration value selects the provider for ingestion, retrieval query embedding, and recalculation, with a single active bean each.
- cloud.ru write paths behave like Giga's (batching, failure-as-value, token logging, persistence).
- Stored embeddings always identify their producing model.
- Query and document vectors stay dimension/provider-consistent within a deployment.

**Non-Goals:**
- Instruct prefixes / role-aware embedding interface (separate change).
- Migrating RAG answer generation off Giga.
- Per-request / per-source provider choice.
- Changing the provider-specific raw V1/V2 endpoints.

## Decisions

### D1: Provider switch via a new props record + one active bean

Add `EmbeddingsProps` (`@ConfigurationProperties("app.embeddings")`) with an enum `provider` (`GIGA`, `CLOUD_RU`), default `GIGA`. Bind it in `application-prod.yaml` as `app.embeddings.provider: ${EMBEDDINGS_PROVIDER:giga}` so the provider is set via the `EMBEDDINGS_PROVIDER` environment variable (repo convention: explicit `${ENV_VAR}` placeholders, e.g. `GIGA_CHAT_EMBEDDINGS_MODEL`), defaulting to `giga` when unset. In `DomainConfig`, define `@Bean("activeEmbeddingService")` twice with `@ConditionalOnProperty(name = "app.embeddings.provider", havingValue = ...)` returning the giga or cloud.ru named bean. Repoint ingestion (chunk handler, Pdf/Txt), the recalculation handler, and the query paths at `activeEmbeddingService` (qualifier or renamed param). Keep `gigaEmbeddingService` / `cloudRuEmbeddingService` beans for the raw V1/V2 endpoints.

- **Why over `@Primary`**: injection points resolve by name, so `@Primary` alone would not redirect them; an explicit active bean + qualifier is unambiguous.
- **Why over per-injection-point conditionals**: one source of truth, no scattered `@ConditionalOnProperty` across handlers.
- Default `GIGA` preserves current behavior when the property is absent (matchIfMissing semantics).

### D2: Recalculation selection follows the same switch

Remove `@Service` from `GigaEmbeddingRecalculationService`; register both recalculation services as `@Bean` in `DomainConfig` guarded by the same `app.embeddings.provider` condition, so exactly one `EmbeddingsRecalculationService` bean exists. `recalculationTaskHandler` continues to inject by type.

- **Why**: mirrors D1; avoids a second competing switch and keeps the handler unchanged.

### D3: Route query embedding through the active provider; keep answer on Giga

Change `TelegramBotUpdatesHandler` and `core/giga/AiModelServiceImpl.askWithEmbeddings` to embed the query via `activeEmbeddingService.getEmbedding(prompt)` (returns `EmbeddingResult` → `vector()`), then `vectorSearch`, then keep `gigaService.askModel(...)` for the answer. `TelegramBotUpdatesHandler` gains the active `EmbeddingService` (passed in `DomainConfig.botUpdateHandlerExecutor`); `gigaChatService` stays for the answer.

- **Why**: `getEmbedding` is already provider-agnostic and returns a vector directly, simplifying the current `CreateEmbeddingsResponse.data()` extraction. Embeddings ≠ chat, so the answer path is untouched.
- **Trade-off**: the query paths now depend on the domain `EmbeddingService` rather than the integration client — acceptable, it is the intended abstraction.

### D4: Implement cloud.ru write paths mirroring Giga

In `CloudRuEmbeddingService`: implement abstract `createEmbeddings(List<String>)` with batching via `OpenAIClient.embeddings().create(...)` (input array), **remove** the no-op `createEmbeddings(DocumentData)` override so the real base path runs, and implement `createEmbedding(text, sourceId)` persisting through the repo. Map failures to `IntegrationFailure.CLOUD_RU_INTEGRATION_FAILURE`; log token usage from `response.usage()`. Add `app.cloud-ru.embedding-inputs-max-count` (`CloudRuProps`) to bound batch size, analogous to `gigaChatProps.embeddingsInputsMaxCount()`.

- **Why over reusing Giga batching code**: providers differ (OpenAI SDK vs Retrofit); share only the model-mapping (D6), not the transport.

### D5: Record producing model on insert

Add `EmbeddingModel model` to `CreateEmbeddingData`. Give `BaseEmbeddingService` an abstract DB-model accessor (each subclass supplies its model) used by `toEmbeddingsData` and `createEmbedding`; extend `EmbeddingRepositoryImpl.insert` to write the `model` column (`Types.OTHER`, as `updateVector` does).

- **Why over a follow-up update**: avoids a NULL window and an extra write per embedding; the model is known at creation.

### D6: Extract shared provider→DB model mappings

Move the `GigaEmbeddingModel → EmbeddingModel` and `CloudRuEmbeddingModel → EmbeddingModel` switches (currently duplicated in the recalculation services) into a shared mapper (e.g. static methods on the integration enums or a small mapper class) reused by both embedding services and recalculation services.

- **Why**: D4/D5 need the same mappings the recalculation services already have; one definition prevents drift.

### D7: Dimension migration following repo precedent

New changelog `db/changelogs/changelog-1.0/2026_12_04__00_00_00__alter_embeddings_vector_size_2048.yaml` (next sequential changeSet id): `UPDATE embeddings SET vector_data = NULL` then `modifyDataType` `vector_data` → `vector(2048)`. Auto-included via `includeAll`. Backfill through the recalculation flow after deploy.

- **Why null-out over unconstrained `vector`**: an unconstrained column lets mixed dimensions coexist, making `vectorSearch` error on dimension mismatch; nulling first means old vectors are gone (NULL distance ranks last) and only 2048-dim vectors are written. Matches changeSet 13.
- **Decision (user, 2026-12-04): fixed 2048, commit to cloud.ru.** The 2048 column is incompatible with the default Giga model (`EmbeddingsGigaR`, 2560-dim), so this change commits the deployment to cloud.ru instruct-3B. The rollout MUST set `app.embeddings.provider=cloud-ru`; the `giga` default only remains viable with a 2048-dim Giga model. An unconstrained column was rejected to keep both providers dimension-agnostic.

## Risks / Trade-offs

- [Null-out discards existing vectors; search degraded until backfill] → enqueue recalculation per source immediately after deploy; NULL vectors rank last rather than erroring.
- [Rollback is not a simple flag flip: column is now 2048, Giga models emit other dims] → rollback requires a reverse migration to the Giga dimension + null-out + Giga recalculation backfill; document this as a forward-fix, not a toggle.
- [Post-migration the 2048 column rejects the default Giga model (GigaR, 2560-dim)] → rollout sets `app.embeddings.provider=cloud-ru`; staying on `giga` requires a 2048-dim Giga model. Documented limitation of the fixed-2048 decision.
- [cloud.ru per-request input/token limit unknown] → conservative `embedding-inputs-max-count` default; handle oversized-input errors like Giga's 413 path (skip/log, surface failure).
- [Multiple `EmbeddingService` beans cause injection ambiguity] → explicit `activeEmbeddingService` qualifier at every repointed injection; raw endpoints keep their named beans.
- [Query-path semantic change (`getEmbedding` vs `createEmbeddings`)] → covered by integration tests for Telegram and RAG search happy path + provider error.
- [Provider/model mismatch during rollout] → single deployment-wide value flips ingestion and query together; recalculation aligns stored vectors to the same model.

## Migration Plan

1. Apply the db-migrate change (null-out + retype to 2048) via the Liquibase K8s Job (prod runs `LIQUIBASE_ENABLED=false`; migrations are a separate Job).
2. Deploy the app with `EMBEDDINGS_PROVIDER=cloud-ru` and `CLOUD_RU_EMBEDDING_MODEL` set to instruct-3B; set the cloud.ru batch-size env var.
3. Enqueue recalculation for each existing source to rebuild 2048-dim vectors; monitor task status.
4. Verify ingestion of a new document and retrieval (Telegram + RAG) return cloud.ru-embedded matches.
- **Rollback**: reverse migration to the prior Giga dimension + null-out, set `app.embeddings.provider=giga`, recalculation backfill with Giga. Treat as a forward-fix.

## Open Questions

- Exact cloud.ru maximum input-array size / token limit per embedding request: pick a conservative batch default now and confirm against cloud.ru docs during implementation; does not change the specs or approach.
