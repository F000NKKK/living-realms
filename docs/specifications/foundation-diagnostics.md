# Foundation logging and diagnostics

Status: core ports, context and no-op sinks implemented; CI verification pending. SLF4J adapter, bounded delivery, tracing exporter and concrete metric aggregation are subsequent infrastructure work.

DiagnosticContext carries correlation UUID, operation UUID, optional parent operation UUID and namespaced scope. root uses the operation as its correlation; child inherits correlation and records immediate parent. IDs supplied by caller. Immutable context is passed explicitly into jobs and handlers; no ThreadLocal or MDC dependency in domain.

LoggerFactory provides category-scoped loggers. Logger.log checks level before evaluating event supplier, evaluates enabled events once, and forwards the unchanged event. Direct emit is a low-level sink operation; it bypasses lazy level filtering. LogEvent holds stable namespaced ID, message template, immutable string fields, optional diagnostic context and optional internal Throwable. Throwable is diagnostic only, never a domain error or wire payload. Callers must redact sensitive data before constructing events. Unexpected supplier defects are not silently swallowed; operational sink failure isolation belongs to adapter. NoOpLogger disables all levels. No mandatory SLF4J dependency in core.

Metrics provides Counter, Gauge, Histogram ports. Counters accept nonnegative increments by caller contract; concrete implementations must document invalid-input handling and thread safety. Gauges allow signed values. Histogram units are defined by owning metric. NoOpMetrics shares stateless handles and intentionally discards observations. Cache metric handles before hot loops, keep names bounded and avoid per-citizen identifiers. No concrete metrics backend, span lifecycle, sampling, rate limiting, or async log queue yet. Backend adapters must not block simulation ticks.

Quality gates cover all new core classes, including disabled-path supplier behavior, immutable field copies, null contracts, context propagation and property-based correlation invariants. JMH smoke measures child context and disabled logging; real performance claims require controlled benchmarks.
