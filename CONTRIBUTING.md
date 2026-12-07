# Contributing to Living Realms

Read [documentation](docs/README.md), [engineering guidelines](docs/engineering-guidelines.md), [Java style](docs/engineering/java-style.md) and [testing requirements](docs/engineering/testing.md) first.

Use JDK 25 and the checked-in Gradle wrapper. Build all loaders with ./gradlew build, or select a single loader using -Pplatforms=fabric, neoforge or forge. Use -Pplatforms=none for pure domain work. Keep platform adapters thin and do not create divergent gameplay implementations.

For a feature: identify the specification, propose changes to unresolved contracts, implement a small vertical slice, test success/failure and update documentation. Record consequential decisions in ADRs. Prefer cohesive commits with imperative subjects. Do not force-push or rewrite shared history. Never include credentials, generated builds, game worlds or private player data. Report unverified checks explicitly.

Maintain [TODO.md](TODO.md) as the canonical actionable backlog in every development increment: add every known unfinished implementation, workaround, defect, missing integration and unverified check before closing the increment. Split active work into concrete subtasks, retain unfinished entries, and distinguish implemented code from verified behavior. Do not silently drop open tasks; link detailed acceptance checklists where needed.

Attribution: Stimul and F000NK. Licensing is pending the owner's decision; no redistribution license is granted. This guide describes engineering workflow, not a contributor license agreement.
