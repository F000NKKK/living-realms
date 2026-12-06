# Foundation Types and structured errors

Status: synchronous Result/Option/Unit/Prelude verified in CI run 47625895410 (JaCoCo gates passed, 78/78 PIT mutants killed, JMH smoke passed). Structured errors, registry and validation verified in CI run 47627317465 (98/98 PIT mutants killed, coverage gates and JMH smoke passed). Async helpers verified in CI run 47627618202. Rust and Rustly inspire semantics only; all Java code follows the project's Java Style Guide. No external Rustly runtime dependency.

## Algebraic types

Java sealed interface Result<T,E> permits Ok<T,E>, Err<T,E> (records implementing the interface); Option<T> permits Some<T>, None<T> (immutable variants). Unit is a singleton value, e.g. enum INSTANCE. No null payloads; nullable external values explicitly converted to Option. Java records are not unboxed Rust structs or C# value types; no zero-allocation promise. Use primitive specialized batch kernels for hot loops. Prelude.none() reuses a stateless None singleton with a localized safe generic cast.

Prelude is a non-instantiable utility class with generic static factories:
- <T,E> Result<T,E> ok(T value)
- <T,E> Result<T,E> err(E error)
- <E> Result<Unit,E> ok()
- <T> Option<T> some(T value)
- <T> Option<T> none()

Use explicit static imports. PascalCase is reserved for type names. Factory and instance methods use lowerCamelCase; no Rust/C# naming or formatting exceptions. Java has no implicit conversion or Rust ? operator; use explicit return, match or andThen.

## Result contract

isOk/isErr, isOkAnd/isErrAnd, map, mapErr, andThen, orElse, match, inspect, inspectErr, unwrapOr, unwrapOrElse, ok, err. map/andThen invoke only Ok branch; mapErr/orElse only Err branch; match exactly one branch; inspect returns original result; unwrapOrElse lazy on Err. andThen preserves E; mapErr changes E; orElse may change error type while preserving T. ok/err convert to Option. No implicit logging or swallowing mapper exceptions. Unchecked unwrap/expect, if supplied for tests/invariants, must not be used for expected failures in production.

## Option contract

isSome/isNone, isSomeAnd, map, andThen, filter, orElse, match, inspect, unwrapOr, unwrapOrElse, okOr, okOrElse. None short-circuits; fallback suppliers lazy. okOr converts absence into supplied typed error; Result<Option<T>,E> distinguishes valid absence from failure. Adapt Java Optional only at foreign API boundaries using Prelude.fromOptional, Prelude.fromNullable and Option.toOptional. No nested nulls.

## Structured errors

Domain errors are immutable records implementing a sealed feature-specific error interface when closed, e.g. ZoneError permits ZoneNotFound, InvalidGeometry, RevisionConflict, AccessDenied. RevisionConflict(ZoneId id, Revision expected, Revision actual) stores actual typed data, not formatted text. Errors are not Throwable. Use exhaustive pattern matching where closed; extension-defined families may use open registered descriptors. ErrorCode is a stable namespaced ID. Common descriptor maps error variant to category, localization key and safe structured arguments; no mandatory message string in each record. Categories include validation, not found, conflict, permission, capacity, unsupported, timeout, cancelled, unavailable, persistence and internal. Accumulate independent validation violations with typed paths. Network codecs expose only authorized safe fields; never Throwable or stack trace. Internal causes remain in diagnostics, not domain payloads. Translate expected external exceptions at adapter boundaries; unexpected defects contained/logged at request/job boundary; do not catch fatal JVM errors as ordinary Err.

## Async composition

CompletionStage<Result<T,E>> (and Option equivalents) plus explicit executor-aware helpers mapAsync, andThenAsync, mapErrAsync, matchAsync where necessary. Expected cancellation/timeout returns typed Err under the operation's contract; no implicit common pool, blocking tick or silent conversion of bugs. Preserve cancellation and context. Java CompletableFuture exceptions are handled at adapter/runtime boundary, not used as normal domain flow.

## Verification

Test all variants, generic inference of Prelude factories, short-circuit/lazy callbacks, null rejection, exhaustive error matching, error conversion, absence versus failure, async cancellation, and scalar hot-path allocation benchmarks. No claim of implementation or zero allocations.

## Structured error implementation notes

ErrorCode.parse accepts untrusted input and returns InvalidErrorCode with Option<String>; direct construction is for trusted constants and rejects invalid invariants. ErrorDescriptor holds category and localization key. StructuredError exposes the descriptor; feature records retain typed payloads. ErrorRegistry is an immutable copy-on-registration snapshot, intended for startup/reload, not hot-path registration. Duplicate codes return typed errors. ValidationPath preserves literal segments; ValidationResult accumulates immutable ordered violations and converts to Result<Unit,List<ValidationError<E>>>. The general registry builder and identity system are separate later work. Diagnostic context is implemented separately; wire-safe argument projection remains pending; raw error payloads must not be sent over the network automatically.

## Async implementation contract

AsyncResult and AsyncOption wrap caller-owned CompletionStage values. mapAsync, andThenAsync, matchAsync and Result.mapErrAsync require explicit executors; inactive branches do not invoke callbacks. No internal executor, blocking wait, automatic retry or exception-to-domain-error conversion. Null stage/payload and callback defects remain programming failures. stage() returns a dependent observation; cancellation of an observer does not cancel shared upstream work. Upstream cancellation propagates as exceptional completion. Typed operational cancellation and timeout are responsibilities of the future job runtime, not these combinators. Context propagation belongs to the supplied executor/runtime. JMH measures completed-stage composition overhead; it does not measure worker throughput or prove scheduler performance.
