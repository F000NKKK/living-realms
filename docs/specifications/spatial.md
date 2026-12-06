# Spatial Engine — preliminary specification

Status: accepted goals; detailed geometry, schema and UX contracts are proposed and must be reviewed before implementation.

## Model

Distinguish Territory (jurisdiction), Settlement, District, Plot (land allocation), Structure (physical construction), Facility (function), Zone (semantic volume), Infrastructure element, Sample (observed evidence) and Blueprint (future intent). They have stable IDs and may reference one another; none is a synonym for another. Coordinates are dimension-scoped. The domain must not use Minecraft classes.

Zone identity, type, layer, owner/scope, shape, style/label, permissions, geometry revision and content sample revision are separate. Types use namespaced IDs and extensible registries, not closed Java enums for addon-defined semantics. A type declares compatible geometry, layer, display defaults, allowed behaviors and validation rules. Data packs may add types. Suggested functional types: residential, industrial, commercial, agricultural, storage, administration, military and custom. Infrastructure includes roadway, curb, sidewalk, crossing, bridge and railway. Architecture includes wall, roof, foundation, window, door, floor and decoration.

## Geometry

Start with inclusive integer block cuboids; normalize corners and use checked arithmetic for volumes. Future shapes include polygon prisms, sparse chunk-local voxel masks, unions, intersections and differences. All shapes expose bounds, exact membership and intersection semantics; bounding boxes are only a broad phase. Do not enumerate huge volumes unnecessarily. Negative coordinates, world height limits, overflow, empty selections and cross-dimension operations require explicit validation. Chunk-local compressed masks and primitive arrays are candidates, not fixed file formats.

## Layers and visualization

Territorial, functional, architectural, infrastructure, engineering, access, learning and planning layers can be shown independently. A block can belong to several semantic layers; e.g., a curb in a road zone and a city territory. Nested or mixed-use buildings are supported. Same-layer overlap rules belong to zone types/policies; do not globally forbid all overlap. Proposed colors are configurable defaults, with names and outlines so color is not the only signal. Server stores semantics; client batches visible translucent geometry, with distance culling, cached meshes and selection highlights.

## Realm Wand / Studio

Create/select two or more points or paint a volume; preview and commit a zone. View toggles layers. Edit changes shape/type/properties and explicitly requests refreshed architectural analysis when relevant. Update reads changed contents without changing geometry. Inspect shows IDs, purpose, revision and learning status. Paint adds fine semantic labels; Plan previews future projects; Connect marks network endpoints; Erase removes metadata without destroying blocks; Copy may reuse a sample. Undo/redo is revision-aware and must not silently overwrite another player's changes. Later Studio provides free camera, zoning, infrastructure, terraforming plans, approval and priorities.

An edit or update is an intentional learning event. Incidental block damage, temporary objects and ordinary gameplay changes do not silently retrain a style. Show dirty/stale status when evidence is outdated. The exact confirmation UX is open; confirmed revisions are the authority for learning.

## Query and learning contract

Dimension + chunk/section broad-phase index, exact shape filtering, deterministic query order when needed. Use immutable/versioned read views and bounded async batch queries. Mutations validate permissions, bounds, overlap and expected revision before atomic publication. Capture only the authorized blocks and relevant state on the server thread in budgeted increments. Workers derive palette/voxel snapshots and semantic features off-thread. Reject stale results or request a new capture; never read mutable world state from an arbitrary worker.

The knowledge engine consumes immutable samples linked to zone and content revisions. Store provenance and allow explicit correction. Indexes are rebuildable derived data. Persistence and client subscriptions must respect dimension, permissions and interest area.

## First slice acceptance

Create, inspect, view, edit, refresh and remove a cuboid in a real world; preserve metadata across saves; support independently colored road, curb and sidewalk zones; demonstrate cross-layer overlap, stale revision rejection and multiplayer authorization. Test exact boundaries, negative coordinates, overflow, index versus brute force, reload and cancellation. More complex geometry and detailed SIMD layout are subsequent design work.

## S1 — bounded semantic zone registry (implementation)

SpatialZoneRegistry is an owner-confined bounded map of immutable cold metadata. The frozen per-session type catalog and dimension bounds are injected by trusted server code; type and layer use NamespacedId. One owner UUID authorizes edit/refresh/remove (authenticated actor must be supplied by a future server adapter); query and snapshot APIs are trusted internal reads, not network permission checks. Each mutation validates before committing, advances a global monotonic Revision and returns typed rejection on invalid input. A deleted UUID can be reused explicitly in the same registry but a previous expected revision cannot authorize the replacement. Geometry/type edits update geometryRevision, explicit refresh updates contentRevision (intent, not captured evidence), and both advance overall revision. Rejected mutations leave state unchanged, including exhaustion. Same-layer overlap is forbidden if either type is exclusive; cross-layer overlaps and nonexclusive same-layer overlaps are allowed. Inclusive cuboids are checked against configured dimension bounds and checked volume limit. Query is exact dimension-filtered linear scan in UUID order; no block enumeration. Snapshot returns an immutable list. Metadata is ordinary bounded JVM objects, not ECS payload; no unbounded per-block structures. No persistence, spatial index, permission delegation, client networking, labels/display defaults or capture pipeline yet. S2 adds a bounded chunk broad phase with exact filtering and differential tests; S3 adds durable storage, authorization integration and reload, S4 exposes Realm Wand operations. Existing per-class JaCoCo and PIT gates now also include core/spatial; CI pending.
