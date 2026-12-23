# Tasks

## 1. Dimension migration + test alignment

- [x] 1.1 Add Liquibase changelog `db-migrate/.../changelog-1.0/2026_12_04__00_00_00__alter_embeddings_vector_size_2048.yaml` (next sequential changeSet id): `UPDATE embeddings SET vector_data = NULL` then `modifyDataType` `vector_data` -> `vector(2048)`; verify it is auto-included (`includeAll`) and `EmbeddingRepositoryIT` runs against the 2048 column with the migration applied.
- [x] 1.2 Align test vector generation (`generateEmbedding()`) and the Giga MockServer embedding fixtures to 2048 dimensions; verify the existing embedding/repository ITs pass at 2048 (no dimension-mismatch errors).

## 2. Producing model on insert + shared model mapping

- [x] 2.1 Extract the `GigaEmbeddingModel -> EmbeddingModel` and `CloudRuEmbeddingModel -> EmbeddingModel` mappings (currently inside the recalculation services) into a shared mapper reused by both recalculation services; verify a mapping test covers every enum value and the existing recalculation ITs still pass.
- [x] 2.2 Add an `EmbeddingModel model` field to `CreateEmbeddingData`, an abstract DB-model accessor to `BaseEmbeddingService` (implemented by Giga and Qwen via the shared mapper), carry it through `toEmbeddingsData`/`createEmbedding`, and write `model` in `EmbeddingRepositoryImpl.insert` (`Types.OTHER`); update all construction sites and tests; verify `EmbeddingRepositoryIT` asserts the producing model is persisted (non-NULL) on both `createEmbedding` and `createEmbeddings`.

## 3. cloud.ru embedding write paths

- [x] 3.1 Add `app.cloud-ru.embedding-inputs-max-count` to `CloudRuProps` (conservative default) and the prod env var; verify the property binds in the Spring context test.
- [x] 3.2 Implement `CloudRuEmbeddingService` write paths: batched abstract `createEmbeddings(List<String>)` via `OpenAIClient`, remove the no-op `createEmbeddings(DocumentData)` override so the base path runs, `createEmbedding(text, sourceId)` persisting vector+model, failure mapping to `CLOUD_RU_INTEGRATION_FAILURE`, and token-usage logging; add a cloud.ru MockServer embedding fixture (2048-dim); verify ITs: batch ingestion persists vectors+model, single `createEmbedding` persists, and a provider error surfaces a failure (not silent success).

## 4. Provider switch wiring

- [x] 4.1 Add `EmbeddingsProps` (`@ConfigurationProperties("app.embeddings")`, enum `provider` GIGA|CLOUD_RU, default GIGA), register it, bind `app.embeddings.provider: ${EMBEDDINGS_PROVIDER:giga}` in `application-prod.yaml` (provider settable via the `EMBEDDINGS_PROVIDER` env var), and add a test-profile value; verify the context loads with the default and with `cloud-ru`, that setting `EMBEDDINGS_PROVIDER` selects the provider, and that an unsupported value fails startup with a clear error.
- [x] 4.2 Add conditional `@Bean("activeEmbeddingService")` variants in `DomainConfig` and repoint the chunk handler and Pdf/Txt services at it; verify an ingestion IT parameterized by provider routes to the Giga stub when `giga` and the cloud.ru stub when `cloud-ru`.
- [x] 4.3 Remove `@Service` from `GigaEmbeddingRecalculationService` and register both recalculation services as conditional beans on the same property; verify a recalculation IT selects the correct provider per config and rebuilds vectors with that provider's model.
- [x] 4.4 Add a regression test that the raw V1 endpoint stays Giga and the raw V2 endpoint stays cloud.ru regardless of the switch; verify hitting V2 with `provider=giga` still returns a cloud.ru-produced vector.

## 5. Retrieval query-path refactor

- [x] 5.1 Route `core/giga/AiModelServiceImpl.askWithEmbeddings` query embedding through `activeEmbeddingService.getEmbedding(prompt)` (keep `gigaService.askModel` for the answer); verify a RAG search IT with `provider=cloud-ru` embeds the query via cloud.ru, returns matching chunks, and generates the answer via Giga.
- [x] 5.2 Route `TelegramBotUpdatesHandler` query embedding through the active provider (pass the active bean in `DomainConfig.botUpdateHandlerExecutor`, keep `gigaChatService` for the answer); verify a Telegram handler test with `provider=cloud-ru` embeds the query via cloud.ru and answers via Giga.

## 6. Integration verification

- [x] 6.1 Run `./mvnw verify` (full IT suite via Testcontainers/Docker) and `./mvnw spotless:check`; verify all tests pass and formatting is clean.
- [x] 6.2 Verify aggregated JaCoCo coverage (`code-coverage/target/site/jacoco-aggregate/jacoco.xml`) is >= 90%; add tests for any uncovered business logic introduced above. (New business logic covered 95–100%: EmbeddingModelMapper 100%, CloudRuEmbeddingService 95.9%, EmbeddingsProps 100%. The ~64% aggregate is the pre-existing legacy baseline; raising it to 90% is tracked as a separate effort per user decision 2026-12-06.)
- [x] 6.3 Run the production-mode build `./mvnw -DskipTests clean package`; verify `core/target/giga-ai-agent-core.jar` builds.

## Workflow follow-up

- Push the branch and confirm Jenkins CI/CD succeeds for the PR before marking implementation complete.
- After review requirements are satisfied, archive the change (`/opsx-archive`) and verify the archived result; checkout main and pull per project archive guidance.
- Deployment rollout (outside this change's code): apply the db-migrate Job, set `EMBEDDINGS_PROVIDER=cloud-ru` + instruct-3B, enqueue recalculation per existing source to backfill 2048-dim vectors, then verify ingestion and retrieval.
- Separate effort: raise aggregate JaCoCo coverage to the 90% project rule (legacy baseline ~64%; database 96%, integration 70%, domain 59%, core 51%, failure 59%).
- FIXED (2026-12-06, separate from this change): `TagRepository.findByNames` now returns an empty list for empty input instead of emitting invalid SQL `WHERE name in ()`; regression test `TagRepositoryIT.shouldReturnEmptyForEmptyNames` added.
