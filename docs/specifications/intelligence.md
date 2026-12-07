# Knowledge, architecture, infrastructure and construction

Status: accepted goals; algorithms and tuning are proposed.

## Shared knowledge

Store world/vanilla and mod knowledge, realm/city/guild knowledge and individual skills separately. Knowledge records have stable ID, provenance, scope, revision, dependencies and schema version. Versioned samples may be explicitly shared, exported or corrected. Migration transfers relevant skills and local traditions; do not store a separate neural network per person. Learning is local/offline by default.

## Hybrid intelligence

Use utility AI, finite-state/behavior-tree execution and bounded GOAP/HTN planning where appropriate. Model city, economy, engineering, logistics and governance decisions above individual behavior. Architecture uses learned component extraction, shape grammars, constraint solving and optional WFC or compact ML scorers. ML proposes/ranks candidates; explicit rules validate functionality and safety. No LLM dependency. An experimental scorer of roughly 100,000–2,000,000 parameters was discussed, not fixed; justify model size and training cost by benchmarks and sample quality. Training runs in the bounded bulk-compute pool, with deterministic seeds and versioned model artifacts. CPU fallback is required; GPU acceleration is optional.

## Architecture pipeline

Capture annotated blocks -> semantic analysis -> extract materials, proportions, openings, stairs, foundations, roofs, room graphs, repeated motifs and component interfaces -> learn style -> generate candidate layouts for a plot -> terrain-aware geometry and decoration -> validate -> preview/approve -> immutable blueprint. Respect style, required rooms, connectivity, accessibility, clearance, material budget, world limits, protected areas and existing structures. Generate variations rather than simply copying whole buildings. Player edits and accepted designs may become additional explicit learning examples. Retain style history so cities can develop distinct districts and architectural epochs.

## Road intelligence

Learn separately marked roadway, curbs, sidewalks, street lights, foundations and related components. Extract cross-section, material palette, width, intervals and connectivity. Model roads as graph edges and intersections/entrances/stations as nodes; include direction, cost, capacity and geometry. Route planning uses terrain, existing construction, slope and access constraints; generate straights, turns, slopes, junctions, bridges and tunnels only where validated rules exist. First learning experiment: teach a short road, request a route between endpoints, preview and generate a compatible new segment. Add complex structures incrementally.

## Construction

Blueprints contain immutable geometry, block states, required materials and validation context. Compile a dependency graph of work orders: site preparation, foundation, structure, access, roof, finishes and commissioning as appropriate. Multiple crews may perform independent orders. Reserve materials exactly once, support cancellation, reassignment, progress and repair. Loaded areas show actual NPC movement and placement. Unloaded work may be represented as virtual progress and deferred block commands, never blind world edits; reconcile permissions, revisions and resources on load. A conflict pauses or replans. Do not spawn completed buildings for free.

## Engineering intelligence

An engineering sample records components, relative geometry, connections, input/output ports, configuration, energy and measured throughput. Reusable modules can be composed into factories. The engineering solver validates power, direction, clearance, inputs, outputs, throughput and configuration, while the architecture generator handles exterior and layout. Commissioning verifies actual machine behavior. Unsupported mod operations or unknown configurations require manual intervention or an adapter; never invent their semantics.

## K1.1 — explicit block evidence core

BlockSample is an owner-confined, explicitly captured snapshot of an already authorized current SpatialZone (source ID, owner, dimension, type and all revisions). The trusted Reader supplies stable NamespacedId plus immutable block properties, never transient Minecraft numeric IDs. None means unavailable, not air. Linear storage uses X fastest, then Z, then Y; inclusive extreme coordinates cannot wrap. A bounded palette deduplicates equal block states; a heap LRMS scope reserves four bytes per block for palette indices. Reference metadata and temporary palette map are not part of that logical byte count; maxPalette limits distinct entries but property strings still require adapter-level limits. Volume and budget refusal, unavailable blocks and palette exhaustion return typed errors; incomplete samples close their scope. No world object is retained. Close releases storage and palette references; no worker transfer or persisted schema yet. Caller must authenticate, use loaded-only reads, ensure current source revision and schedule within tick limits before game integration. Core coverage and mutation gates include the new package. Actual capture UI, ticket validation, persistence and style extraction remain open.

## K1.2.1 — owner-thread admission gate

SampleCaptureGate is a pure platform service intended to be shared by all authenticated server requests. Authorization through PlayerZoneAccess, exact target dimension, layer visibility and target revision precede world reads. A configured per-capture volume limit and shared per-tick block quota bound synchronous reads; each admitted attempt consumes its entire volume, even on failure. The gate rechecks the full source record and visibility after capture and closes unpublished samples on any refusal or unexpected failure. No successful sample is retained by the gate; ownership transfers to the caller. Reentrant capture/reset and foreign-thread use are trusted contract violations, not expected admission errors. This is not yet a network action or a loaded-only Minecraft adapter. The caller must consume the UI ticket, bind reader to the authenticated world, reset quota once per server tick, and arrange sample storage/closure. Concrete metadata bounds and production tick budgets remain to be implemented and measured.

## K1.2.2.1 — loaded-only Minecraft reader and world budget

A request-local shared loader adapter reads directly from ServerChunkCache.getChunkNow and LevelChunk.getBlockState, never asking the world to load/generate a chunk. It validates Y, caches converted native BlockState identities up to 256 entries and preserves namespaced block IDs plus string properties. Block entities, NBT and runtime numeric IDs are excluded. State metadata is bounded to 256 UTF-16 code units per identifier component, 32 properties, and 128 units per property name/value. Core capture also rejects oversized metadata with METADATA_CAPACITY and rolls back the scope; the native adapter maps unavailable or unsupported states to None. The server world reserves a separate 4 MiB logical child ceiling for samples, with initial conservative 4096 blocks per capture, 8192 per tick and 256 palette entries. These are configuration decisions, not measured safe latency thresholds. The owner tick resets the shared gate. A trusted package-private entry checks wand and current target, then revalidates owner/dimension/revision/layer through the gate. It is not yet a network action: the future caller must consume a live UI ticket, transfer successful samples to an owned repository or close them, and drain storage before world shutdown. Actual loaded/unloaded behavior and all loader compilation are pending CI/runtime checks. No extra reads in ordinary ticks beyond resetting the counter.
