# Project rules
- Spec-first: read specs/welfare-benefits-service.md before any work.
- One acceptance criterion at a time. Write the failing test first, show it failing, then implement, then run the full suite.
- Do not move to the next criterion until I say so.
- Java 21, Spring Boot 3, constructor injection.
- Integration tests use Testcontainers (PostgreSQL, Kafka). No mocks for the database.
- Money is stored as integer minor units, never floating point.
- Never invent performance numbers. Only report what a command printed.
- After each criterion, add one short line to AI_WORKFLOW.md: what I asked, what Claude produced, what I changed or rejected and why.
- Small commits, one per criterion.
