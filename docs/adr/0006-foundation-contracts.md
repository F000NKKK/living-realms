# ADR 0006 — Foundation contracts and structured errors

Status: accepted direction; detailed API proposed.

Use Result/Option/Unit with sealed variants Ok, Err, Some, None and static Prelude factories ok(), err(), some(), none(). Borrow semantics from Rust and Rustly, never their language-specific naming or formatting. Follow Java Style Guide without exceptions. Expected domain failures are typed immutable records, not exceptions. Compose operations with explicit results; translate external exceptions at boundaries and retain diagnostics internally.

Use pragmatic CQRS, domain-owned repositories, revision-aware transactions, post-commit events and a small logging/diagnostics abstraction. Keep Foundation independent of Minecraft, use explicit constructor injection and bounded async execution. No mandatory enterprise framework. Implement in small slices driven by Spatial Engine.
