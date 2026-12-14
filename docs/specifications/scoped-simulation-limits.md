# Scoped simulation limits

Every simulation workload must define separately configurable limits at four logical levels: world (authoritative save/instance), kingdom (polity/capital UUID), settlement UUID and resident UUID. A world is not a dimension. Sibling instances have independent quotas and progress independently, subject to ancestor ceilings, shared physical resources and memory/CPU backpressure. No simulation job executes under the quota monitor. Native world mutation remains on its owning server thread; independent planning uses existing partitions/schedulers. Concurrent admission is not evidence of parallel native execution.

Authenticate kingdom membership through SettlementRegistry.polityOf and resident membership through population. A submitted scope never grants authority. On membership changes reconcile and re-admit outstanding claims. Queued work charges three ancestors; assignment charges resident; requeue releases only the resident, retirement all levels. Uncertain effects keep claims.

Transport initial defaults: 32768 world, 4096 kingdom, 256 settlement, 1 resident assignment. Constructor configurable; not final balancing or runtime config. One assignment is a temporary legacy route restriction, not a one-stack cargo rule. Resident inventory target: player-style 36 main slots including hotbar, armor and offhand, native stack sizes, multi-stack orders and exact slot reservations; no invisible extra stock. Preserve personal and work items during migration.

Audit all gameplay caps and singletons, including orders, routes, farming, production, meals, schools, stock designations, cargo, demography and building. Keep genuine technical bounds (protocol frames, native item stack limits, route search budgets and memory budgets), scale through partitioning and bounded work batches rather than disabling safeguards. Update archive/codec limits with runtime admission. Do not silently drop old saved items.

Implemented: in-memory quota bookkeeping and transport core. Runtime scheduling, all other workload migrations, player inventory integration, configuration and durable custody are open.
