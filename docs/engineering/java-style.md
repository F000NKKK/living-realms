# Living Realms Java Style Guide

Status: proposed engineering standard adopted for new code; mechanical formatter enforcement is not yet implemented.

## Layout and naming

Java 25; UTF-8, LF, four spaces, no tabs, final newline. Prefer lines under 120 characters; avoid wrapping that obscures meaning. One public top-level type per file, package names lowercase; types PascalCase; methods/fields/locals lowerCamelCase; constants UPPER_SNAKE_CASE. Use descriptive domain names (ZoneId, BlockPoint, WorkOrder) rather than generic Manager/Helper or Hungarian notation. Boolean predicates use is/has/can/contains as appropriate. Acronyms in compound identifiers follow Java casing (ZoneId, CpuExecutor). Keep imports explicit, grouped and sorted; avoid wildcard imports in production code. Braces for control flow, even single statements.

## Types and contracts

Use records for immutable value objects; defensively copy mutable components or document ownership. Prefer final classes, small focused interfaces, composition and sealed types only for genuinely closed hierarchies. Extensible registries use namespaced IDs, not enum constants. Avoid inheritance merely for code reuse. Package by feature, not by global utils/models/services directories. Default to package-private; expose minimal stable API. Use constructors/factories to enforce invariants. No public mutable fields; primitive arrays may be private hot storage with scoped access.

Use explicit units in names (tick, block, nanos, bytes), checked arithmetic when domain bounds can overflow, and deterministic comparators. Do not use null as ambiguous failure; use Optional for suitable absent return values, typed results for recoverable failures, and exceptions for violated contracts/unexpected failures. Never swallow exceptions. Document thread affinity, ownership, lifecycle, side effects, numeric tolerances and failure semantics on public or non-obvious contracts. Keep Javadoc meaningful, not a paraphrase of names.

## Implementation and performance

Prefer clear loops over stream pipelines in measured hot paths; streams are acceptable in cold code. Avoid boxing, transient allocations, premature reflection and synchronization contention in hot loops. Preserve scalar reference algorithms for SIMD. No hidden common-pool async calls. Name executors and make dependencies explicit. Never hold a lock across I/O or call into external code under a shared lock without a documented protocol. Prefer immutable snapshots or exclusive partitions to broad locking. No busy waiting on game threads.

Keep functions and classes cohesive; split by responsibility, not arbitrary line counts. Comments explain why, invariants and compromises. Avoid dead code, commented-out implementations, speculative abstractions and TODOs without a clear reason. Use structured SLF4J logging with placeholders, no per-citizen per-tick logging. Do not log secrets or excessive player data.

## Tests and resources

JUnit tests name observable behavior; test boundary and failure cases, not implementation details. Use fixed seeds and controlled clocks. Platform integration tests are separate from pure Java tests. JSON/TOML IDs are stable namespaced values where applicable; localize user-facing strings. Gradle changes use pinned versions and explicit configuration.

References: Java language specification and API docs for Java 25; project .editorconfig. These rules are project-specific, not a claim of adopting an external style guide wholesale.
