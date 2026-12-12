# Roadmap

Status: scope ordering, not release dates or completed milestones. See the [canonical TODO backlog](../TODO.md) for actionable unfinished work and verification.

## Foundation (current)

Repository bootstrap, independent core and three Minecraft 26.3 loader adapters, pinned toolchains and CI. Core spatial primitives exist. Confirm each build and actual client/server startup. Finalize engineering standards and performance baseline. Design and implement the minimal Foundation contracts (Result/Option, identity, registries, logging, commands/queries, repositories, lifecycle and bounded jobs) alongside the first Spatial Engine consumer. See [Foundation](specifications/foundation.md).

## Mandatory Memory System and ECS foundation

Living Realms Memory System is a first-class Foundation milestone, not an optional optimization. Complete M0–M6 in the [Memory System specification](specifications/foundation-memory.md) before production ECS storage; integrate M7–M9 alongside ECS, job runtime and simulation. The ordered track is budgets/reservations → ownership scopes → allocators and scratch → primitive columns/bitsets → generational slots → shared leases → ECS storage → runtime/simulation integration → diagnostics and measured optimization. Foundation messaging, repositories, transactions and events can progress independently where they do not depend on native memory. Every ECS and simulation-owned resource must use the memory ownership contract; no direct unmanaged storage. Release readiness requires lifecycle, cancellation, leak, concurrency and scale verification.

## Foundation acceptance

See [M0–M9 acceptance](specifications/foundation-acceptance.md) for implemented contracts, CI gates, reproducible diagnostics and outstanding platform/runtime measurements. Implementation completion is not release readiness. The next development track after technical acceptance is the first playable vertical slice below.

## First playable vertical slice

1. Spatial: registry, dimension-scoped cuboids, layered semantics, revisions, indexing, permissions and persistence.
2. Realm Wand: create/view/edit/update/inspect/erase with colored overlays, multiplayer synchronization and [feature-scoped UI architecture](specifications/ui.md).
3. Knowledge: explicit sample capture and local style storage; async runtime primitives, scalar kernels and benchmark fixtures.
4. Road intelligence: learn roadway/curb/sidewalk example, generate a new segment and preview/approve it.
5. Simulation/construction: integrate verified Memory System, ECS stores and bounded jobs; event scheduler, persistent citizens, small physical crew, material reservation and visible road construction; benchmark logical citizens headlessly.

The slice must let a player establish a settlement, teach a road example, request a road, see colonists build it and reload the saved world. Neural training is not required for this first slice.

Gameplay UX: craft and place a dedicated Capital Block to establish the first city of a polity. Subsequent settlements branch from that polity through a separate crafted Settlement Block (not another capital). Founding a settlement and setting goals should be the normal player actions. Automatically discover eligible storage and production blocks, infer functional areas and derive citizen work from demand. Do not require per-container or per-building manual zoning, or diagnostic commands, as routine gameplay. Realm Wand remains available for deliberate architectural plans, teaching examples and overrides. Automatic discovery never grants inventory access: enforce settlement membership, protection and explicit permission boundaries independently.

## Player-first gameplay acceptance

Every native integration begins with a player story and a visible success, failure and cancellation flow. No typed commands, restart, rejoin, manual archive repair, developer diagnostics or knowledge of ECS/UUIDs in ordinary play. Diagnostic commands are developer tools, not feature completion. Changes must be visible in the current running world, with bounded automatic retries for temporary conditions. Use in-world previews before irreversible actions, explain refusals in plain localized language, preserve resources on refusal, and revalidate on confirmation. Verify each story with a real client on all loaders; green CI alone is not gameplay acceptance.

First founding story: craft the marker, read its preview and confirmation controls in its tooltip, right-click a candidate to preview the initial 9×9-chunk claim with four side walls spanning the dimension’s build height, move the candidate if its outline is red from overlap, then deliberately confirm the same position with sneak + right-click. Switching away from the marker stack that opened the preview cancels it. Confirm using the same hand. No marker consumption during preview. Existing claims keep their recorded bounds; founding does not expand old claims on load. Restore existing owned markers normally. Remaining acceptance: real-client verification of red and green outlines and localized refusal reasons, tooltips with remapped keys, automatic crew recovery, robust same-tick competing placements, real client test. Normal management must move to marker/NPC interaction and automatic jobs rather than typing commands.

### Marker pickup, migration and emergent states

Picking up a registered founding marker is an explicit owner-only menu action with confirmation, inventory space check and no change to archived ownership, territory or population. Ordinary mining of registered markers is blocked; unregistered blocks remain ordinary blocks. Replacing the correct marker at its old anchor restores access, without creating another crew. Missing marker must ultimately not pause ongoing simulation.

Migration is a separate, deliberately confirmed story: choose new site, preview both territories and the population split, confirm, then relocate approximately 70% of the existing population (preserve UUIDs, professions and knowledge; rounding policy to be finalized). About 30% remain with their homes and local infrastructure. The old settlement becomes an autonomous polity with its own government, economy, diplomacy and eventually military decisions; the new settlement remains player-controlled. Existing buildings and territory do not teleport. No automatic declaration of war on the player. A later transactional migration implementation must validate capacities, ownership, archive consistency, physical arrival, and failure recovery before any irreversible split. No migration from simple marker pickup; no silent state loss, duplication or manual restart. AI economy, autonomous government and military/diplomacy are dependencies, not implemented features.

### Autonomous architectural development

The interim plains-village house catalogue compiles Minecraft's shipped template to a detached plan with exact block states, explicit ground dependencies, and paired doors and beds. Its material quote uses the same placement groups. The Build tab checks the wand-selected 7 × 7 plot at nearby heights without changing terrain, including the west entrance landing. For a site without earthworks, the preview can now check an idle adult’s exterior walk to the west landing and back without crossing the footprint. A verified idle adult already at the landing counts as a zero-step approach; another worker is not sent to an occupied cell. The checklist prices the exact position-bound work proposal: ordered top-down cuts, bottom-up grounded fill, and the complete grouped house. One bed or door costs one item, regardless of occupying two cells. The plan now orders grounded fill and structural slices bottom-up. Per-group dependencies are explicit, disconnected geometry is refused, and the entrance door is deferred to its own final operation. Height bands outside level reach require a raised working stance; a safe way to reach that stance, and any needed scaffolds, are not yet designed. The designated barrel is read without reservations. Up to 24 initial placement groups can be rehearsed in order with the eight-block construction search window and one shared bound of 1,536 unique live route-edge probes. The fixed-size one-tick cache shares physical observations between approaches and retreats; simulated placements still block routes, and retreat is checked after each group. The rehearsal checks a loaded-only native sightline from each proposed stance, treating earlier virtual blocks as solid. A full schedule, exact native placement, terrain execution, mixed-stock debits and grouped recovery are still required before accepting a build order. Shallow gaps now produce an exact, bottom-first foundation proposal terminating on verified ground. Deep, obstructed or unknown columns are not approved. The read-only survey compares shallow cuts through dirt or grass against grounded fill; it chooses the fewest terrain edits of the heights it checks. Clearing must still be authorized and executed with material/route checks; the survey cannot prove terrain provenance or break any block. Road connections may cross height gaps as suspension bridges with two verified anchors; that is a separate capability from foundation filling.

See [autonomous architecture and cultural knowledge](specifications/autonomous-architecture.md): functional procedural building rules work without any examples, optional demonstrations guide style, and migrating polities may evolve independently. Begin with shelter geometry, then plot selection, real materials and autonomous construction. No player commands or restarts in the normal story.

Founding with a marker reuses one bounded terrain survey for all four starter residents. The ordinary two-block horizontal, one-block vertical neighborhood is preferred; if it is too small, the survey checks up to three blocks horizontally and two vertically without rescanning the inner cells. Preview still requires all four valid sites, excludes the marker column and never counts protected, obstructed or unloaded positions. This does not grade the terrain or choose a house footprint.


## Expansion

- 0.2–0.4: virtual citizen LOD, general construction, road network and architectural generation from multiple examples.
- 0.5: server recipe discovery, citizen recipe unlocks on resource acquisition and knowledge sharing (including libraries), vanilla block/workstation interaction coverage, production planning, economy and logistics; extension contracts develop alongside use cases. See [production and citizen knowledge requirements](specifications/production-knowledge.md).
- 0.6: autonomous settlement planning, territory, permissions and Studio tools.
- 0.7: SDK stabilization and optional Create engineering, industry and rail integration.
- 0.8: states, diplomacy, trade and intercity infrastructure.
- 0.9: profiling, migrations, crash recovery, multiplayer and large-scale performance stabilization.
- 1.0: release after gameplay, compatibility, licensing and performance gates are satisfied.

Performance, cross-loader and Linux/Windows/macOS compatibility, safety and tests accompany every phase. Native integrations require all three host adapters in the same increment and independent OS validation. Measure 100, 1,000, 10,000 and 100,000 logical citizens before claiming support; one million aggregate citizens is exploratory. Avoid creating empty modules for every future subsystem.

### Alpha 0.1 implementation ordering

The active branch is P1d in the canonical TODO: four-founder demographic lifecycle, verified economic admission and native appearance. Follow with full quality-gate and real-client acceptance, durable permission-aware resource discovery, independent housing and work assignment, and the first visible autonomous shelter/road construction loop. Experimental work-site dispatch now chooses a free adult for an explicitly selected standing cell and reuses the bounded authorized route engine; this is staging, not construction. Core now has acknowledged construction progress and bounded logical item claims; native material extraction and block placement remain gated. The current experimental 42-texture modular catalog (v3 art pass: centered higher-resolution eyes, softer face masks, seven connected voxel hairstyles, coordinated palettes and age/sex silhouette) and inherited age/height projection are a first visual slice; detailed body meshes, wardrobe and runtime acceptance remain open. Terrain steps remain experimental; clearing an interrupted step or settling onto a new support should preserve the bound entity, and full foot clearance during the swing still needs work. Do not mark the alpha complete until the command-free player story works on all three loaders. The later LOD, professions, economy and scale milestones remain open.

### Citizen visual assets

The first physical crew uses original Living Realms citizen models, skins and animations (or assets with explicit redistribution and modification permission). MineColonies is a visual reference only: its code is GPLv3 and its art assets are separately All Rights Reserved. No copied models, textures or skins enter the repository or release without explicit permission and documented provenance. Use a shared modular citizen model with independently replaceable profession clothing and skins, while keeping logical ECS citizens independent of physical Minecraft entities. First prove a small persistent crew working on an approved road; scale with virtual citizens and measured LOD in later phases.
