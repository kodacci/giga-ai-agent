---
name: verify
description: Build and run this repo's integration tests to verify changes. Use before marking code work complete, or when asked to verify/test. Pass an IT class or Class#method as arguments for a targeted run; no arguments runs the full suite.
---

Verify changes in this Maven multi-module repo. All tests are `*IT` integration tests run by failsafe during `verify` — `./mvnw test` runs nothing.

1. Check Docker is up: `docker info`. Testcontainers (PostgreSQL/pgvector + Kafka) needs it. If the daemon is not running, stop and ask the user to start Docker Desktop — do not attempt to start it yourself.
2. Pick the scope:
   - `$ARGUMENTS` empty → full suite: `./mvnw verify`
   - `$ARGUMENTS` = IT class or `Class#method` → find which module contains the class (usually `core` or `database`), then:
     ```bash
     ./mvnw -pl <module> -am verify -Dit.test='<arguments>' \
       -Dsurefire.failIfNoSpecifiedTests=false -Dfailsafe.failIfNoSpecifiedTests=false
     ```
3. Run with a long timeout (up to 600000 ms) or in the background; the full suite takes minutes. Never run test forks in parallel — MockServer uses fixed ports 10035–10037.
4. On failure, read `<module>/target/failsafe-reports/*.txt` for stack traces and summarize root causes; don't paste raw build output.
5. Report pass/fail counts, failing tests with causes, and the coverage report location: `code-coverage/target/site/jacoco-aggregate/` (`jacoco.xml`, `index.html`).
