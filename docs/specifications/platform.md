# Platform, persistence, multiplayer and rendering

Status: accepted baseline and design constraints; runtime features remain planned.

## Platform matrix

Minecraft 26.3 on Fabric, NeoForge and Forge, Java 25, Gradle wrapper. Pinned dependency versions live in gradle.properties. Build separate artifacts with shared pure Java sources; do not fork gameplay logic. The loader-specific adapters own lifecycle, registries, networking, permissions and transfer APIs. Extract shared Minecraft-facing code when APIs allow; core and public domain contracts remain independent. Upgrade all platforms together once upstream availability and CI allow it. Client classes must not load on dedicated servers.

## Persistence

Use world-local versioned data under livingrealms/ with manifest, spatial data, population, settlements, realms, knowledge, economy, infrastructure, projects, extension payloads, snapshots and journals as needed. Vanilla owns physical blocks and standard world data; do not duplicate the whole world. Compact segment formats for large arrays are proposed; small metadata may use NBT through platform ports. Define schema versions independently from mod version, migration, validation, checksums where useful, atomic file replacement and bounded recovery. Unknown extension payloads must survive missing addons. Journal operations and reconcile with actual world state after crashes; never assume separate files and Minecraft chunks share an atomic commit. Asynchronous persistence captures immutable state under ownership rules and has a controlled shutdown policy.

## Multiplayer

Server is authoritative for all mutations, learning, inventory and construction. Client sends validated commands and subscribes to scoped views, not arbitrary world-write requests. Use stable IDs, expected revisions, permission checks, request limits, bounded packet sizes, pagination/chunking, delta updates and resync on gaps. Clients receive only relevant visible zones or aggregate statistics. Roles may include ruler, planner, engineer, administrator, entrepreneur and citizen; permissions are independent of labels. Do not expose private player/realm data to unauthorized clients. Single-player uses the same server logic.

## Rendering

Use Minecraft's rendering abstractions; no direct OpenGL or Vulkan calls in shared gameplay code. Native Vulkan compatibility is a design constraint, not tested support. CPU workers may prepare immutable meshes and visibility data, but render-thread ownership governs GPU upload/destruction. Batch overlays, cull by distance/frustum, cache revisions, avoid entities for every marked block. Future citizen rendering may use instancing and animation LOD if compatible. Profile client FPS/frame times separately from server TPS.

## Distribution

CI matrix checks core independently and builds each loader separately; sources and runtime artifacts are distinguished. A successful build alone does not prove runtime loading or compatibility. Before a public gameplay release, verify client and dedicated server for every supported loader and document optional integration versions.

### Host directory synchronization

Core's AtomicFile retains its existing atomic replacement contract. The explicit replaceAndSync operation accepts a DirectorySync capability chosen by the host composition layer; it performs the existing forced file write and atomic move, then asks the host to force the parent directory. Linux and macOS attempt the same portable NIO directory-channel operation through their respective adapters. Windows returns UNSUPPORTED rather than inventing a portable directory flush. A provider failure is propagated; any sync exception or UNSUPPORTED outcome occurs after file publication, so callers must reconcile rather than blindly retry. FORCED reports successful provider invocation, not proof against power loss or a joint transaction with Minecraft chunks. This is an opt-in cold persistence capability exercised by real-host tests, not yet installed in gameplay persistence or a new format. No OS-specific simulation or storage allocator is introduced.

### Shared game-server composition

All three loaders delegate actual server start, end-tick, save signals and stopping to ServerWorldLifecycle in Minecraft common. It owns only cold lifecycle metadata and borrowed identity, requires the same owner thread and server, opens world then simulation, rolls back partial startup through the existing placement/world/simulation shutdown sequence, and refuses restart after a failed cleanup until an explicit same-owner stop succeeds. Save signals and ticks cannot schedule new work while opening or draining. A world-start admission refusal is an error, not a silently empty running session. If world and simulation cleanup both fail, the original error retains the secondary error as suppressed. No additional LRMS/ECS storage or scheduler, no new persisted format; OS-specific persistence capability injection into this boundary remains future work.

MinecraftRealmZones selects RuntimeHost at startup and injects its DirectorySync into the existing LRMS-admitted single-flight WorldCheckpoint. When at least one archive was published, the worker forces their common directory once before acknowledging successful revisions; a supported force failure preserves dirty revisions and the preceding outcome. Windows UNSUPPORTED explicitly retains ordinary atomic replacement semantics. No joint transaction with Minecraft or power-loss guarantee. Standalone Core stays free of host implementations; loader artifact validation requires the four runtime host classes and rejects diagnostic linkage. No extra storage manager or worker.
