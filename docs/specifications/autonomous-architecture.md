# Autonomous architecture and cultural knowledge

Status: A1 functional shelter geometry implemented; integration and later stages proposed.

## Player stories

A new settlement with no observed buildings should develop basic shelter, storage and production from population needs and learned construction/recipe capabilities. The player need not teach every building category, enter commands, restart, or manually assign every task. A player may optionally demonstrate architecture with Realm Wand and influence the shared style. A few examples expand a style vocabulary rather than cap available building functions. After migration, inherited knowledge is shared initially, but the autonomous old polity and the player polity may diverge independently.

## Functional versus stylistic knowledge

Functional constraints describe access, interior volume, weather protection, supported structures, storage and workstations. Procedural rules generate candidates without a preset building catalog; A1 ShelterPlan generates an enclosed rectangular volume with floor, roof, wall, two-block entrance and interior clearance. Width/depth 5–11, wall height 3–5, orientation and roof currently fixed. No stored schematics, no block allocation proportional to volume, no per-citizen neural model. A2: choose plots using loaded terrain, material capabilities, roads and zoning; validate supported foundation and entrance accessibility. A3: choose real block states and material counts, make a revision-bound construction proposal and reserve permitted resources. A4: schedule work automatically through ECS; execute with loaded-world/protection checks, no free materials or destruction of player structures. Pending prerequisites should be shown in plain UI and retried under bounded budgets.

Stylistic learning: extract reusable features (palette, roof form, openings, facade rhythm, proportions), maintain shared bounded knowledge with source provenance and confidence, and blend with functional rules. Zero examples use primitive construction rules; one or a few influence compatible features; more examples improve variation, not authority to bypass functional requirements. Later support new building categories by constraints, not only observed copies. Keep explicit teaching and allowed observation; never treat arbitrary private player structures as authorized construction resources. No AI-generated code execution, model-per-NPC, or unbounded memory. Migration copies or shares immutable knowledge snapshots, then uses independent versioned evolution.

## Acceptance

- Without examples, visible starter construction proceeds when terrain, access and materials permit.
- With sparse examples, functional building diversity remains available and style changes are traceable.
- Invalid plots and inaccessible entrances fail safely; no chunk forcing, duplicate materials or overwrite of existing structures.
- Plans are deterministic for equivalent inputs; test all supported dimensions, inclusive boundaries and integer overflow.
- Player sees progress, blockers and cancellation without commands or restart. Construction and migration must be tested in real clients, separate from green CI.

## Unified block semantics

Owner requirement: every vanilla registry block, including every flower, plant, decorative state, technical block and mechanism, must have explicit Living Realms category tags. Multiple independent tags may coexist: category, material, construction role, production/storage function, environmental needs and hazards. Standard Minecraft data-pack block tags under livingrealms are the shared loader-neutral vocabulary, extensible by mods and datapacks. The initial resource set is intentionally incomplete; category/classified is a union of semantic categories, not a blanket wildcard. Missing classification is an explicit audit failure, never permission to build. Use actual Minecraft 26.3 registry export and resolved tags to enumerate gaps with tools/audit_block_taxonomy.py; export adapter and full coverage still required. State-specific properties (waterlogging, support, door pairing, orientation, damage, collision, stability, access) and protection must be checked at use; a role tag is a candidate filter, not authorization. Any damaging block is excluded from ordinary construction role membership. Construction, farming, decor, production, storage and navigation consume the same vocabulary. Runtime reload must invalidate relevant cached proposals; no restart requirement for normal gameplay. Do not copy vanilla recipe catalogs or manufacture capabilities from names.

### Exact registry evidence (developer-only)

Set environment variable `LIVINGREALMS_BLOCK_TAXONOMY_AUDIT=true` for a dedicated server smoke run. At world startup, the shared native adapter exports the actual built-in block registry and resolved membership of the 33 current Living Realms taxonomy tags to the world-root `livingrealms-block-taxonomy/` directory; the smoke harness copies that directory into its report. Run `python tools/audit_block_taxonomy.py <report>/livingrealms-block-taxonomy/blocks.json <report>/livingrealms-block-taxonomy/resolved-tags.json`. A nonzero result identifies the remaining semantic gaps and dangerous role assignments, not a reason to block ordinary world startup. No player command, no diagnostic export by default, no artificial classification wildcard. Future taxonomy tags must be registered in the audit vocabulary; full arbitrary external-tag discovery and reload evidence remain open. Explicit EULA acceptance is required for dedicated-server smoke. Do not claim full coverage without running this audit against the target registry.
