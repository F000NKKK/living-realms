# Living Realms Java Style Guide

Status: proposed engineering standard adopted for new code; mechanical formatter enforcement is not yet implemented.

## Layout and naming

Java 25; UTF-8, LF, four spaces, no tabs, final newline. Prefer lines under 120 characters; avoid wrapping that obscures meaning. One public top-level type per file, package names lowercase; types PascalCase; methods/fields/locals lowerCamelCase; constants UPPER_SNAKE_CASE. Use descriptive domain names (ZoneId, BlockPoint, WorkOrder) rather than generic Manager/Helper or Hungarian notation. Boolean predicates use is/has/can/contains as appropriate. Acronyms in compound identifiers follow Java casing (ZoneId, CpuExecutor). Keep imports explicit, grouped and sorted; avoid wildcard imports in production code. Braces for control flow, even single statements.

## Types and contracts

Use records for immutable value objects; defensively copy mutable components or document ownership. Prefer final classes, small focused interfaces, composition and sealed types only for genuinely closed hierarchies. Extensible registries use namespaced IDs, not enum constants. Avoid inheritance merely for code reuse. Package by feature, not by global utils/models/services directories. Default to package-private; expose minimal stable API. Use constructors/factories to enforce invariants. No public mutable fields; primitive arrays may be private hot storage with scoped access.

Use explicit units in names (tick, block, nanos, bytes), checked arithmetic when domain bounds can overflow, and deterministic comparators. Do not use null as ambiguous failure; use Foundation Option for normal absence and Result for expected failures in owned contracts. Use Java Optional at foreign API boundaries as needed. Errors are immutable typed records; exceptions are reserved for violated contracts, unexpected defects and foreign API boundaries. Never swallow exceptions. Document thread affinity, ownership, lifecycle, side effects, numeric tolerances and failure semantics on public or non-obvious contracts. Keep Javadoc meaningful, not a paraphrase of names.

## Implementation and performance

Prefer clear loops over stream pipelines in measured hot paths; streams are acceptable in cold code. Avoid boxing, transient allocations, premature reflection and synchronization contention in hot loops. Preserve scalar reference algorithms for SIMD. No hidden common-pool async calls. Name executors and make dependencies explicit. Never hold a lock across I/O or call into external code under a shared lock without a documented protocol. Prefer immutable snapshots or exclusive partitions to broad locking. No busy waiting on game threads.

Keep functions and classes cohesive; split by responsibility, not arbitrary line counts. Comments explain why, invariants and compromises. Avoid dead code, commented-out implementations, speculative abstractions and TODOs without a clear reason. Use the Foundation logging port with structured fields and lazy formatting; the default adapter uses SLF4J, no per-citizen per-tick logging. Do not log secrets or excessive player data.

## Tests and resources

JUnit tests name observable behavior; test boundary and failure cases, not implementation details. Use fixed seeds and controlled clocks. Platform integration tests are separate from pure Java tests. JSON/TOML IDs are stable namespaced values where applicable; localize user-facing strings. Gradle changes use pinned versions and explicit configuration.

References: Java language specification and API docs for Java 25; project .editorconfig. These rules are project-specific, not a claim of adopting an external style guide wholesale.

## Rust-inspired contracts, Java style

Use Result<T,E>, Option<T>, Unit and explicit static Prelude imports (ok, err, some, none). Type names follow PascalCase (Ok, Err, Some, None); methods follow lowerCamelCase without Rust or C# naming exceptions. Borrow semantics only, not formatting conventions. See [Foundation types](../specifications/foundation-types.md).

## Named constants and stable identifiers (mandatory)

No magic strings or numbers in executable logic. Name protocol IDs, registry keys, error codes, localization keys, configuration keys, masks, bit widths, limits, units, timeouts and domain thresholds at their narrowest owning scope. Reuse standard constants such as Integer.SIZE rather than redefining them. Use UPPER_SNAKE_CASE and immutable typed constants where possible. Do not scatter repeated identifiers across handlers, adapters and tests.

Compose identifiers from stable namespace/domain roots and one local key; derive error code and translation key from the same suffix. Define public typed descriptors in feature-owned catalogs. Keep constants independent of Java class names and user-facing message text. No reflection-based identifier generation. Do not rename published persisted/network identifiers without compatibility review and migration.

Ordinary unit tests reference the same typed descriptors and constants as production; never assert transient exception message wording. Independent compatibility fixtures intentionally assert literal published identifiers, formats and boundary results to detect accidental drift. Give meaningful names to repeated fixture values, concurrency limits and seeds. Inline 0/1 for obvious arithmetic, empty counts, increment, comparison and elementary indexing, literal test inputs/expected results and local diagnostic argument labels are not magic values. Do not invent meaningless ZERO/ONE/STRING constants or global dumping grounds.

Resource files that cannot import Java constants retain explicit stable identifiers; cross-check their consistency in integration tests. Code review enforces this policy; automated lint is a future gate and must avoid false positives for literal fixtures.

## Null guards (mandatory)

Use explicit static import java.util.Objects.requireNonNull and the single-argument requireNonNull(value) form for trusted preconditions. Never duplicate argument names as string messages or create a wrapper solely to simulate C# nameof. Use structured Result errors for expected invalid external input. Tests assert exception type and behavior, not incidental null-guard message text. A diagnostic message with genuinely additional context is a separate, explicitly reviewed exception to this convention.
