# Foundation logging and diagnostics

Status: core ports, context and no-op sinks verified in CI run 47628375676. SLF4J bridge implemented in minecraft-common; verification pending. Bounded delivery, tracing exporter and concrete metric aggregation remain subsequent infrastructure work.

DiagnosticContext carries correlation UUID, operation UUID, optional parent operation UUID and namespaced scope. root uses the operation as its correlation; child inherits correlation and records immediate parent. IDs supplied by caller. Immutable context is passed explicitly into jobs and handlers; no ThreadLocal or MDC dependency in domain.

LoggerFactory provides category-scoped loggers. Logger.log checks level before evaluating event supplier, evaluates enabled events once, and forwards the unchanged event. Direct emit is a low-level sink operation; it bypasses lazy level filtering. LogEvent holds stable namespaced ID, message template, immutable string fields, optional diagnostic context and optional internal Throwable. Throwable is diagnostic only, never a domain error or wire payload. Callers must redact sensitive data before constructing events. Unexpected supplier defects are not silently swallowed; operational sink failure isolation belongs to adapter. NoOpLogger disables all levels. No mandatory SLF4J dependency in core.

Metrics provides Counter, Gauge, Histogram ports. Counters accept nonnegative increments by caller contract; concrete implementations must document invalid-input handling and thread safety. Gauges allow signed values. Histogram units are defined by owning metric. NoOpMetrics shares stateless handles and intentionally discards observations. Cache metric handles before hot loops, keep names bounded and avoid per-citizen identifiers. No concrete metrics backend, span lifecycle, sampling, rate limiting, or async log queue yet. Backend adapters must not block simulation ticks.

Quality gates cover all new core classes, including disabled-path supplier behavior, immutable field copies, null contracts, context propagation and property-based correlation invariants. JMH smoke measures child context and disabled logging; real performance claims require controlled benchmarks.

## SLF4J bridge

Shared platform sources use the SLF4J 2 fluent API. Structured metadata keys are named constants; user fields are prefixed to avoid reserved-key collisions. Causes stay internal, optional context is forwarded without MDC. The adapter does not provide nonblocking delivery itself; the configured backend owns delivery and buffering. Logback is a test-only dependency of the standalone common adapter module and is not packaged into loader JARs. Adapter tests check all levels, metadata and cause forwarding, disabled paths and null contracts; JaCoCo gates apply independently. Adapter mutation and disabled-path JMH smoke checks are configured; verification pending. Adapter property checks and concurrent backend delivery verification remain outstanding.

## M9.1 memory observations

Explicit LRMS, session and JVM snapshots are available without registering an unbounded per-entity metric series. Worker pool measurements are estimates and never used to authorize release; owner-side session sampling is separate from JVM-wide management sampling. See [memory profiling](memory-profiling.md) for interpretation and measurement procedures.
