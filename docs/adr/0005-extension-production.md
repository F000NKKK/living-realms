# ADR 0005 — Universal production and optional integrations

Status: accepted direction.

Context: colonies should work with modded production rather than a closed vanilla profession list; Create is a key optional integration.

Decision: discover server recipes and registries; describe operations with extensible execution providers. Keep JEI optional and do not infer machine behavior solely from recipes. Ship Create as a separate addon with engineering, industry, logistics and railway capabilities. Keep loader-specific API use in adapters.

Consequences: arbitrary unsupported machine behavior cannot be guaranteed; providers must validate actual interactions and resource authority. SDK contracts evolve from working integrations; no mandatory Create/JEI dependency.
