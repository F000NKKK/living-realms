# Whole-shelter planning

The existing canonical journal order and its bounded sequence preflight remain
unchanged. The separate `ShelterBuildPlan` searches for a complete alternative
order before reserving or placing any permanent block. It is not called by
gameplay and does not authorize or modify a journal, inventory, or world.

A plot survey accepts a north approach at floor height or one step lower
on verified firm ground, with two clear cells above the floor height for
local entry clearance. Natural level terrain does not need a manually
placed landing block. Unknown space or a deeper drop still refuses;
this does not certify the full resident path.

## No-scaffold search

1. A trusted host supplies one detached terrain and worker snapshot, one known
   refuge whose feet and head are outside the blueprint, and deterministic candidate
   stands. Every initial blueprint cell, including permanent targets and entrance
   clearance, must already be clear and approved before route search. The host
   must verify that the permanent target is buildable from each proposed stance.
2. Candidates are considered in canonical geometry-index order. For each
   candidate, verify a way from the refuge to a working stance, virtually add
   the solid cell, then verify the route from the stance back to the refuge.
   The worker's body must not occupy the proposed cell, and the placement must
   be in reach. The snapshot supplied to later checks sees all earlier actions.
3. If a sequence leads to a dead end, undo the last virtual addition and try a
   different index. Return only the full, immutable list of solid placements, or
   a typed refusal. Neither branch creates materials nor returns an executable
   partial prefix. Route callbacks and memory admission are bounded; the host
   must also bound each route calculation. Budget exhaustion is not proof that
   there is no feasible order.

Returning to one refuge after every block is a conservative first planner, not
an optimal walk. The host still needs to connect actual support, climbing and
swept-body checks to it, and independently revalidate the real approach and exit
before each native mutation. An alternative sequence needs a versioned approval
and recovery identity; never reinterpret an existing save's canonical cursor.

## Scaffolding follow-on

When the bounded no-scaffold search returns no schedule or reaches its limit, a
separate bounded planner may evaluate a sequence with temporary NPC scaffolding
using available materials. It must include placement, safe elevated work,
egress and removal of every temporary section. Only NPCs may place the temporary
block. A player may break a section in one action without drops. That edit
invalidates a route or plan that depended on it; rebuilding must be authorized,
needed, safe and stocked. Cleanup cannot delete a support or route in use. No
such temporary blocks or vertical behavior are enabled by this implementation.

The canonical preflight and the separate alternative-order search remain cold primitives. Both are included in mutation-test selection along with work-stand checks. Full synthetic route success does not establish physical support or native climb behavior. The alternative search still delegates actual swept-body and support admission to a trusted detached terrain adapter and has no persisted execution identity.

## Bounded flat-site adapter

A diagnostic adapter detaches a footprint and its local surroundings before
searching. Only known open cells and a small set of full-cube supports are
admitted; protected, unloaded, occupied or unsupported shapes cannot become
walkable by inference. The snapshot is indexed once. A single reusable
cardinal connected-component search tests approach and return on the current
virtual state. Previously scheduled full cubes can support work at the same
height; virtual body obstruction applies after every action. A short
face-connected approach to the placement cell must also remain open.

On the flat-site pass, the plan tries floor, then roof, then walls
(canonical geometry order within a group) so low walls do not close off
work below the roof. This is placement from an existing walking level, not
navigation onto the roof. It leaves canonical save cursors untouched. The
Minecraft adapter is opt-in and read-only; it is not installed as a gameplay
command, and the trusted host still supplies permission and occupancy. No
support assumptions about hatches, arbitrary modded blocks, steps or
temporary scaffolding are added here.

## Persisting an independently selected order

The opt-in LRSQ record stores an immutable refuge and complete ordered list of
solid geometry indices and stances. It carries a SHA-256 fingerprint of the
unchanged canonical LRPS blueprint payload (order, worker, settlement, approval,
dimension, materials and costs). Loading requires both the matching approved
plan and an independently retained digest of the selected sequence, so even a
different valid sequence of the same approved building is not silently selected.
The record has its own magic and the existing bounded CRC32C envelope.
This is content binding, not host authentication or proof of native durability.

The validator rejects partial sequences, duplicate or clearance-only indices,
and stances that conflict with an already placed cell or are out of reach.
Terrain, physical reach and escape must still be revalidated against live state.
No existing journal cursor, recovery directory schema or default loader is
changed; keep the sequence outside the canonical recovery directory until a
versioned execution and recovery path owns it.

The flat-site adapter now has a no-support-first fallback over a host-ordered list of at most 16 temporary full-cube walkway supports and a separate available support count. Only NO_SCHEDULE or SEARCH_LIMIT permits trying the fallback. Each support must initially be open, outside the blueprint, one block below the refuge walking plane, and reachable for placement. After the complete permanent sequence, the private grid models all permanent solids and checks each temporary removal in reverse order, choosing a working stance reachable before removal and still connected to refuge afterward. It returns immutable install/build/remove lists only on complete success. The snapshot is discarded on any failure. This does not search arbitrary scaffold geometries, account actual stock, register the special block, climb, or execute native mutations; the host must authorize the cells and independently validate every actual action. The no-support attempt and fallback each have the same explicit search budget.

The temporary-support pass delays wall cells at feet and head height directly
beside a proposed walkway. Otherwise an individually safe wall placement can
cut the whole far side off while work remains there. This is a deterministic
priority, not a bypass of the per-action route checks. The native diagnostic
requires a recognized full-cube material as well as an authorized allowance,
and samples only already-loaded cells. It does not create, reserve, restore,
or delete a temporary block in the world.

An explicit diagnostic stepped-site mode expands the same connected-component scratch to the bounded volume, accounting its additional array bytes before allocation. Cardinal moves may change elevation by at most one full block, requiring both supported body cells and the extra head clearance above the lower column for ascent and descent. The no-temporary attempt still runs first; a supplied temporary cube can now be at another elevation in this mode. Every temporary installation rechecks that its original working stance remains connected after addition, just as removal checks after deletion. This is a conservative full-cube step model, not native jumping, climbing, special-block registration or an automatic scaffold shape search. A failed bounded plan is not proof of global impossibility.

The delayed-wall priority uses each individual support's own elevation in stepped mode, rather than only the original refuge walking level.

Automatic support selection is an explicit cold diagnostic mode using the same single sampled site. It first tries ordinary construction. If that bounded search refuses, it streams candidate cells in stable X-fastest order, and considers only known open outside-blueprint cubes with two clear cells above. At most 64 candidates with face access from a reachable stance get a trial per round; unreachable air does not consume that allowance. A candidate must have a safe installation stance and strictly increase the refuge-connected component. The largest observed gain wins (first coordinate on a tie); after each selected addition the complete permanent schedule is searched again. At most the authorized allowance of 16 supports is selected; reverse cleanup remains mandatory before returning a schedule. Unknown/protected cells are never candidates. The heuristic is neither globally minimal nor exhaustive, and the total permanent search work is bounded by up to 18 invocations of the supplied attempt limit. If stepped search
still refuses after the greedy phase, it discards those tentative supports
and tries one alternate layout of exterior corner stands. At each corner it
reuses a verified reachable stand where possible, or proposes at most one
supported temporary cube on either adjacent side. This puts worker reach
near the upper corners rather than just increasing walkable area. The
complete placement and reverse-cleanup checks are unchanged. This remains off the tick path and does not create, reserve or persist native temporary blocks.

## Temporary block registration

`livingrealms:construction_scaffold` is registered identically by Fabric, Forge and NeoForge using a shared full-cube block definition, zero hardness/resistance, immovable piston reaction and no loot. Its model uses the vanilla bamboo-plank texture as a placeholder, with English and Russian names. There is deliberately no registered BlockItem, recipe or creative tab entry. Registration is unconditional for registry parity; ordinary players cannot obtain a placement item through the mod. Operator commands and third-party mods are outside that restriction. The block is not yet a recognized general citizen support or approved permanent construction material. No normal gameplay places it until order-bound authorization, stock, route validation, recovery and safe cleanup are integrated. Actual break behavior and loader parity still need real client/server acceptance.

## Order-bound scaffold action proposals

`ShelterScaffoldOrder` binds a complete approved permanent sequence and at most sixteen unique temporary cells with exact reverse cleanup to the order, settlement, worker, revision and dimension. It reuses the saved sequence validator and checks territory and work reach. The owner must independently authenticate the selected schedule and provide an acknowledged progress cursor. Before permanent work, a missing previously installed section proposes repair; an unacknowledged existing block, unknown cell or foreign block refuses the action. Once permanent work is confirmed complete, missing cleanup cells propose absence acknowledgement, not repair. A matching native block type alone is never ownership evidence. Every proposal needs fresh route, occupancy, protection, stock, ownership and native save checks before execution of permanent material costs or native scaffold effects. The descriptor is bounded cold reference metadata, not a second ECS or a native mutation permit. No durable temporary cursor, cross-order exclusion, physical repair or automatic deletion is activated by this step.

## Scaffold checkpoint transitions

The cold descriptor can now prepare an exact action against a detached identity-bound checkpoint and derive a successor only from the same descriptor, unchanged checkpoint and matching host-attested durable effect. Installation increments the installation cursor, repair increments only the serial, verified permanent completion opens cleanup, and verified removal or absence increments the reverse-cleanup cursor. Every accepted transition increments a monotonic serial so replaying a repair against the published successor is rejected even though its positional cursors are unchanged. A terminal proposal does not advance. Live preparation and LRSC publication share the same cursor and minimum-effect serial checks: serial must cover every acknowledged installation, permanent completion and removal, and an empty installation cursor requires serial zero. Repairs can increase the serial without moving either cursor. An impossible checkpoint is rejected before any terrain observation. Serial exhaustion, stale proposals and mismatched confirmations fail closed. These operations are pure: the host must serialize work, authenticate the effect and saved state, publish the successor against the actual authoritative checkpoint, and retain exclusion across uncertain writes. No filesystem codec, native mutation, stock transaction or cross-order claim domain is introduced.

## Immutable scaffold checkpoint archive

LRSC version 1 stores the exact approved-plan fingerprint, independently supplied territory, refuge, bounded installation and reverse-removal actions (including stances), permanent sequence and checkpoint cursors/serial. Publication uses a new file, existing atomic record writer and CRC32C. The returned SHA-256 digest covers the entire payload including progress; recovery requires the independently selected digest, not a filename scan or latest-file guess. Decode bounds counts before allocation, rejects changed plan or territory, validates the complete scaffold schedule and rejects impossible progress/serial combinations. Loading returns detached metadata only: bind again and independently reconcile native world, inventory, ownership and any pending effects before resuming. No generation-selection writer, native transaction journal, cross-order exclusion or runtime activation is added here.

## Construction site exclusion

ShelterSiteClaims is a bounded owner-thread cold reference domain (16 active leases, no new ECS or bulk storage). Ordinary and scaffold orders share the same admission path. It conservatively reserves the entire exact local planning grid rather than individual blocks; that includes intermediate movement, support, head clearance, work and retreat space. The caller must pass the original authenticated grid. Overlapping inclusive grids in the same dimension, duplicate orders and workers are rejected, with no terrain or stock side effects. Exact lease identity prevents stale or foreign release; unverified cancellation or cleanup retains exclusion. A verified handoff means the host has reconciled pending effects, removed scaffolds, moved workers clear and protected any remaining permanent footprint. Other dimensions may reuse coordinates. This trades parallelism for simple bounded exclusion and does not reserve paths outside the grid or replace the existing material claims. Server wiring, persistent exclusion restoration and physical proof remain required.

### Cold site exclusion recovery

The host supplies an independent complete identity inventory, the exact authenticated original local grids and schedules (for scaffold orders from selected LRSC records), and relevant authenticated completed footprints. Recovery validates inventory completeness, duplicates, completed footprint conflicts, then provisionally admits every site in a new owner-thread domain. Only the complete domain and its fresh leases are returned; no partial batch is published on failure. Include sites with uncertain pending effects or completed cleanup until verified handoff is durable. Completed footprint validation is bounded by the existing capacity; the host retains protection beyond this catalog and for subsequent admissions. This is detached exclusion restoration, not automatic startup, file selection, physical verification or mutation permission.

### Shared temporary material allowance

ShelterWorkReservations now accounts for one frozen ordinary-item cost per scaffold order in the same stock domain as permanent construction. Sixteen cold lease references and sixteen extra LRMS integer counters are bounded by the existing capacity. Initial reservation follows exact permanent admission; the owner must acquire both before dispatch and roll back untouched permanent work on refusal. Replenishment adds a single support cost only from fresh unclaimed stock. An exact prepared INSTALL/REPAIR may spend only after a synchronous host-attested durable block, stock and checkpoint commit. Refusal consumes nothing; uncertain effects quarantine the allowance, and committed serials cannot be replayed. Cleanup never refunds spent items. Unused stock remains claimed until verified handoff, independently of permanent order retirement. The host must stop affected work after uncertainty and reconcile before recovery; this is not yet a physical inventory lock, atomic combined admission, native journal, or persisted temporary allowance.

### Combined initial admission

The shared stock domain exposes reserveSiteOrder for ordinary and scaffold work. It binds the scaffold descriptor internally to the supplied exact approved plan/grid, preflights capacity and protected footprints, aggregates permanent and temporary item costs into one sorted demand and reads each item once while stock mutation is excluded. It publishes the site lease and both logical allowances only after the combined stock check and callback-free site admission succeed. Refusal or stock-reader exception leaves neither a new site lease nor new item claims. The returned scaffold lease exposes its exact descriptor for subsequent proposals. The trusted owner must use a single site domain, authenticate the grid/schedule, provide a stable complete stock snapshot, and protect external structures. This is initial logical admission, not physical transaction durability, durable combined recovery or a replacement for the existing placement protocol. Canonical permanent cursor semantics are unchanged.

### Existing work decks

The Minecraft approach and placement checks accept a dry, stable vanilla or Living Realms scaffold immediately under a construction stance. Both body and head cells must be clear. Passing through a scaffold shaft remains a movement rule, not permission to stop and work inside it. Permanent founding and spawn rules are unchanged. The ordinary deck route and retreat still require the existing loaded-path, occupancy, reach, territory and protection checks. This does not install or remove scaffolding, authorize climbing for construction, or enable autonomous orders.

### Retreat through existing scaffolding

A trusted construction host may lend the same authorized native citizen projection used for ordinary movement. Selected approaches can then reuse loaded shaft edges. Before the native write the retained retreat search must still connect to the distinct refuge using only existing terrain and scaffold edges. Its two-cell mask rejects a planned block in any route body column; the native shaft reader also checks the actual swept bounding box against the hypothetical block. Missing, unstable, wet or occupied scaffolding is not traversable. If the projection is not supplied, the previous level-walking policy remains. This does not activate the construction host, install temporary blocks, or permit a write without the existing journal, stock and protection checks.

Native acceptance (isolated Fabric 26.3 fixture): the actual resident reached a dry deck two blocks above the starting cell, one admitted floor block was placed from the deck, and the resident returned along the scaffold route. The runtime first forced the pending intent; the exact authorized barrel slot decreased from 64 to 63 while its second 64-item stack stayed unchanged. A cold read after Save and Quit found the placed block, both counts and the unresolved intent, without an applied receipt. No automatic replay, ordinary-world activation, scaffold installation or complete shelter was exercised.

Before selecting or revalidating a scaffold work deck, the native adapter confirms that its cached distance still traces to a sturdy, loaded anchor. It follows same-family scaffold cells down at the same distance or sideways at exactly one less. This rejects a deck in the tick between support removal and vanilla's propagation, without waiting or loading a neighboring chunk. The cold check reads at most 128 cells per deck; no positive result is cached. An unconfirmed, over-budget or dynamically shaped anchor defers work. Player collisions, vanilla tick behavior, founding and normal travel are unchanged.

Native refusal regression (isolated Fabric 26.3 fixture): after the same elevated approach and a forced pending intent, remove the shaft's ground anchor in the very tick of native admission. The deck still reports its old stable distance, but the live work-stand check blocks placement before a world or barrel write. Progress stays at zero and the no-effect intent clears without an applied receipt. After restoring the anchor, the resident can descend. A cold read after Save and Quit found air at the target, both source stacks at 64 and no remaining pending or receipt for this test order; a separate existing order's journal remained byte-identical.

The detached geometric preview can reuse a confirmed existing dry scaffold as top support. It is not open space, a permanent foundation, or a block the planner can install over or remove. The snapshot uses the same live anchor verification as work admission, only through loaded, authorized coordinates in the selected site, for at most 64 candidate decks. The forecast still has no pass-through, vertical shaft, or climbing edges. It admits no order, does not reserve materials, and cannot replace native revalidation.

Native preview acceptance (isolated Fabric 26.3, a 5 × 5 prepared plot): the same player-facing preview from an existing Realm scaffold reported 96 distinct permanent placements and no additional temporary supports. Removing the anchor invalidated the same forecast before the cached distance updated. Neither preview changed any plan cell or the existing deck. This is a geometric schedule only; material admission and actual construction are separate.

### Selected-order placement identity

An authenticated selected schedule can describe each paid ordinal using the
verified schedule digest, its exact geometry cell and its preceding paid
cell. The first entry has no predecessor. This is a read-only description,
not proof that either block was placed. The canonical routing adapter still
refuses the first divergent ordinal; it never converts a selected ordinal
into a canonical cursor.

Native regression (isolated Fabric 26.3, default feature settings): on a
prepared 5 × 5 starter plot, the owner-facing forecast found 96 permanent
placements and needed no new supports. After the same first 25 floor blocks,
the selected sequence put roof cell index 100 before wall cell index 25.
The cold-read selected record reported the correct predecessor (index 24),
while canonical routing refused this divergent entry. The forecast placed no
blocks, reserved no items, and did not start a build.

The independent LRSP record stores only the most recent paid placement in
the selected sequence. The first publication requires ordinal zero and an
intact matching pending intent. Later publications require the exact
previous record and the next ordinal, not a numerically greater geometry
index. Both records must match the independently authenticated schedule and
the frozen material cost. The pending file is retained; the legacy LRPC
codec and its discovery paths are unchanged. This bounded, off-tick file
operation assumes exclusive ownership and independent proof of durable
world and inventory effects from the host. It does not infer a debit,
complete a world save, or resume a build automatically.

A cold Minecraft adapter now checks the saved paid predecessors in that
selected order and then the exact target and inventory slot of a matching
pending record. It rejects missing predecessor geometry, a foreign intent
and a partial write in either direction. A successful read reports the
observed target/source chunks, not a save barrier or a logical-save proof.
In an isolated Fabric 26.3 save from a real earlier elevated placement,
the read found cobblestone and stock 63 in the charged slot; the other slot
remained 64 and was rejected as evidence. When the test sequence was
reordered to require a block that was still absent, the otherwise matching
target and slot were refused. No applied receipt or replay was issued.

A cold physical barrier is available for that exact selected evidence.
After the read succeeds it forces only the existing Anvil region files
backing the placed block and debited slot, deduplicating a shared region,
then forces the existing region directory through the selected host
provider. The observation must still match afterward. The owner must
authenticate the dimension and keep it quiescent for the entire call.
Unsupported sync, external chunk payloads and incomplete effects cannot
acknowledge this barrier. Actual Linux forcing was checked on an isolated
saved Fabric world. No logical save, receipt or restart behavior follows
automatically from this operation.

The detached selected publisher composes the physical barrier with an
independent host logical-save acknowledgement for the exact checkpoint,
then rechecks the physical observation before replacing the selected
receipt. It forces the receipt directory and reads back the new receipt.
A missing or reconstructed acknowledgement cannot publish; a failure
during receipt publication is uncertain, not a rollback. The pending
record remains in place and the caller must not retry automatically.
Linux verification used an actual earlier Fabric world's saved block and
barrel. Missing logical acknowledgement wrote no receipt. Successful
publication used a separate test-only logical authority and journal;
ordinary server start and autonomous execution do not call this publisher.

### Whole-shelter material check

The trusted Minecraft host can compare all permanent costs of an exact materialized shelter with one loaded authorized ordinary barrel. The check shares worker, footprint, foundation, source and registry-cost admission with the actual reservation. It reports required, unclaimed available and missing quantities for each item; existing claims in the same reservation domain reduce the available quantity. An unknown source never becomes an invented zero. A completed check allocates no site or stock claim, consumes nothing, and is not authority to execute a geometric preview.

Native material regression (isolated Fabric 26.3): a 96-block plan against a 95-item barrel reported a one-item shortage and the reservation refused without leaving a claim. With 128 items, reserving 96 left 32 free for subsequent checks; both exact slots still held 64. Cancellation released the logical claim. After Save and Quit, a cold read confirmed unchanged stock and air at the target. The test did not submit a construction schedule or expose a new player control.

For a player-selected clear starter footprint, the existing **Check site** action also prices the same all-cobblestone example used by the route preview. It compares the requirement against the player's ordinary main inventory stacks and reports the shortfall without adding another button. Equipment, named or otherwise modified stacks, and settlement storage are not counted. The checklist is informational: it does not reserve anything, move materials, approve a route, or start work.

Native checklist acceptance (isolated Fabric 26.3): the authenticated site-check command returned need 96, personal stock 95, missing 1; after adding one ordinary block it returned stock 96, missing 0. Sixteen modified blocks were excluded in both checks. The action left all three inventory slots and the selected floor cells unchanged.

### Selected native scaffold installation

Before the loaded-world write, the live coordinator writes and reads back one
immutable LRSF record. It binds the independently selected LRSC checkpoint
to the exact action, stance, target and installation UUID. It has no item
cost, barrel slot or inventory permission. Old paid LRSD records cannot be
read as free installs. The native action rechecks work reach, support,
occupancy, protection and the retreat route. The default launcher admission
is denied; the first live action is supported only in an unpublished Fabric
single-player game with Living Realms and its known dependencies. Ambiguity
after a write stops the action rather than retrying. It still cannot build
the permanent house or advance the durable cursor automatically.

The cold observer reads only the region for the requested scaffold. A match
requires the managed dry state, the actual position and the original order
and installation UUID. An ordinary player scaffold or foreign claim does not
match. The physical barrier forces the region file and directory and rechecks
the exact block, without loading or forcing a barrel region.

After a complete physical match, the off-tick publisher asks the independent
logical owner to save the exact next LRSC cursor and select its digest.
Readback checks the successor's plan, territory, schedule and cursor against
the original permit. The publisher forces the successor file and its
directory, rechecks the physical evidence, then publishes and reads back one
LRSR receipt binding the independently selected install and successor digests.
It forces the receipt directory; an existing receipt never invokes a second
logical save. Journal and region reads or forces by themselves cannot choose
the logical successor. Missing acknowledgement, partial physical effects, or
an uncertain publication never authorize replay or cleanup. The old cursor
and pending debit remain; ordinary game dispatch still has to call this
coordinator with real world and stock exclusions.

The ordinary Build-tab staging action can assign an idle adult already at the chosen refuge. That adult must have the exact saved whole-block rest and match the live projection. Only the assigned resident is excluded from that forecast; the founder and other physical occupants still count. The zero-step task uses the normal route arrival handler and cannot bypass a save, stock check or explicit approval.

A readable authorized starter barrel may contain fewer blocks than the complete permanent requirement, including zero. The ordinary staging and approval paths bind the exact depot, geometry and costs without a full-stock gate, allowing the live construction order to create its own shortage demand. The read-only readiness preview still reports the shortage and creates no order. An unknown or unauthorized barrel refuses admission; no material is held or debited by staging or by the inert approval archive. A paid placement still requires a fresh exact native debit and all route, journal, and placement checks. The player can designate a quarry after the order enters live construction; supply dispatch counts delivered and in-transit material against the same order. Direct Build requests retain the exact arrived token through pre-publication refusals, with attempts separated by at least 100 ticks and the existing staging deadline. Only successful single-flight publication admission consumes the request; failures after submission do not automatically replay the archive. Native full-loop acceptance and long-duration supply/restart recovery remain open.

The current native scaffold pilot still stops after one installed section; that native write does not prove a durable successor. A terminal scaffold result leaves its journal and placement untouched, marks the site paused and frees the resident for other work. An unavailable host refuses the attempt instead of reserving a worker for a mutation it cannot perform.

A quiescent archive may prepare the next scaffold intent only after re-reading the exact selected prior intent, confirmed successor and receipt and matching the saved physical claim. The following action must still be a new installation from current observations: a missing, foreign, or unknown section, reused token, or pre-existing intent grants no continuation. This off-tick preparation does not move the worker or apply the second block.
The Anvil reader accepts a completely written payload whose final sector lacks padding, as in a flushed native save, but still refuses truncated bytes and allocations outside the file.
The native placement bridge accepts a following intent only with the complete ordered prefix of exact claim identities. Each prior installation must still be loaded, dry, anchored, permitted, and match the original token; a replacement section cannot authorize continuation. The bridge does not add a gameplay scheduler or automatic restart.
The cold continuation also verifies the entire previously installed prefix in the same quiescent archive before and after the next intent; the latest receipt does not excuse a missing or substituted earlier section.
Scaffold preparation and native installation use the same bounded construction retreat window as permanent work. The longer window still rejects blocked corridors, unsafe body space and unloaded terrain.

Starter-home placement verifies a direct corridor without graph search. If that corridor is unsafe, the owner captures a bounded flat-site snapshot in short pulses. A single worker finds the shortest flat escape of at most 32 moves, including refuges up to 32 blocks away. Snapshot capture skips cells that cannot occur on such a path, using the sum of Manhattan distances to the two endpoints. The worker visits four integer-index neighbors per cell and allocates no positions while exploring them. Snapshot and search share a monotonic deadline: five seconds for up to 96 approved placements in the active scope, then one second per additional started band of 96, capped at 15 seconds. The owner-side slice remains at most 128 cells or approximately one millisecond, whichever comes first. This is a local proof, not an automatic multi-section scheduler; a future section must supply its own verified refuge, scaffold access and cleanup before it can build. No prefix is a safe escape: the complete path is checked against live terrain before journaling and again before placement. A failed search stops that placement without creating the block or debiting its stock. A final placement with an extended proof can return along its checked waypoints. The active starter builder distinguishes confirmed native arrival, temporarily missing/inconsistent projection, and a genuinely unreached stance. A lost route record can still represent a committed arrival; compare the resident's authoritative logical rest and exact native position before deciding. Missing or unsettled projections retain the same order, ordinal and pending journal capability and retry on the existing cadence, discarding only obsolete detached retreat scratch. Only a genuinely unreached candidate is rejected for navigation replanning. No placement, resource debit or new route admission follows from logical arrival alone. Existing ownership, worker eligibility, order lifetime and durable mutation rules remain unchanged.


### Independent cubic sections
The detached shelter search can solve one axis-aligned N × N × N cube, intersected with the approved blueprint at exterior edges. Canonical Y/Z/X indexing visits only that cube's cells; required air is checked before considering any placement and placement indices remain those of the approved blueprint. Each solid placement must have an approach and return to the section refuge with the new solid already present. The refuge cannot lie inside the work cube or be a future solid elsewhere in the blueprint. A failure, exhausted budget or incomplete route publishes no section or usable prefix. The site planner applies the existing stepped-route rules to a separately bounded halo supplied as immutable detached terrain; already-installed neighboring blocks and scaffold paths are not inferred. The owner-side prefetch primitive captures the halo in pulses of at most 128 loaded reads or approximately one millisecond, with LRMS admission. An existing Foundation single-flight worker receives only immutable geometry, and copied sample bytes; it never receives the terrain callback. The owner can continue building while off-thread computation runs. The exact order, revision, cube, halo, and refuge must remain current until the result is consumed; a stale result is discarded, not revived by a later match. A successful result remains speculative until the owner re-reads the same halo in equally bounded pulses. Any changed sample, including unloaded clearance or missing support, discards the proof even if the scope was not advanced. The tracked revision must still catch changes between pulses. The lease stays held during recheck and is released on refusal, delivery or shutdown; a worker only borrows its snapshot. The host still needs to supply tracked terrain revisions, revalidate real movement/claims before work, and wire the prefetch loop into gameplay. No inter-section dependency or execution authority is granted here.


### Resuming after a temporary obstruction
During an already admitted starter build, a changed target, missing prefix block, lost clearance or route obstruction is checked before any write. The builder waits briefly and retries the same position; no stock is debited on refusal. A separate guarded clearance action may remove a wrong, ordinary block from the exact approved next target. A journal-confirmed intent may be reused in the current live session only when the exact native adapter establishes NO_EFFECT (no write attempted). A successful placement consumes it; an uncertain effect stops the job and is never retried. The same intent can use a freshly verified direct escape corridor if its old corridor is obstructed, but the approved target and exact inventory observation do not change. This does not auto-repair player edits or replan permanently blocked sections; those cases fail closed without losing the recorded prefix.


Clearance refuses a block matching the blueprint, any container or block entity, an unbreakable or non-ordinary block, an occupied cell, unknown or unsafe neighbors, and any target supporting the verified retreat path. It preserves native drops. The placement cursor does not advance and no stock changes during clearance. The next tick must recheck the native cell, occupants, exact stock, authorization, and escape route before placement. Only the exact target is eligible, never arbitrary terrain or a blocked corridor. A correct block observed before a debit intent exists is recorded separately as a zero-debit observation, at the same exclusive ordinal path. The file binds the exact plan and selected schedule identity, and cannot be decoded as or replace a normal stock intent. After the journal is confirmed, the live owner re-reads the exact block, verified prefix and escape route; it advances the live order without placing or charging anything. A matching block that appears after a normal debit intent exists is not automatically adopted, and no startup replay is introduced.

### Buffered storage relocation
The detached relocation planner reserves a site outside the work area for the same storage type, footprint size and slot count, and selects enough verified outside buffer capacity for every occupied slot. Stacks are not split or merged, and the original slots are restored. The Minecraft adapter can read loaded vanilla barrels, single chests and both halves of a correctly connected double chest. It refuses loot tables, locks, named containers, unavailable chunks and unsupported storage; it never unpacks loot or writes blocks. For each stack it hashes the native registry-bound item encoding, ordering map keys deterministically and bounding nesting and encoded size. This captures count, damage, names and other serialized item components without changing any slot. The removal gates reject any nonempty source, missing or extra buffered stack, modified component data, incorrect restored container or nonempty buffer. The per-slot classifier distinguishes untouched, transferred, duplicated, missing and conflicting states using exact component fingerprints; an uncertain state does not imply a retry. The owner-thread storage order requires both the physical save receipt for the exact selection and journal path and a fresh observation of the active container and every buffer. It checks the complete expected inventory after the pending move using the confirmed count for that leg. A mismatch retains the pending step and blocks another selection. Reinspection can confirm the same step without repeating a write. Neither inventory observations nor the receipt alone authorize block removal.


A per-slot relocation journal seals both exact addresses, item and component identity, approval revision, dimension, and bounded native item bytes. Publication uses a new file only, requires file and directory durability, and verifies readback against an independent SHA-256 identity. A partial write or failed durability remains unresolved and is never silently replaced. The native codec decodes only exact supported item data and rechecks the count and component digest. A startup verifier can recheck one already saved pending move while the host excludes writes. Before applying a move, the host must durably bind the approved plan, selection, ordinal and published journal identity to the world. The verifier takes these from an independent checkpoint. It never searches the journal directory or infers progress from inventory. It reuses the bounded region force and reread operation, cannot publish or apply a transfer, and provides a single claim per verification. The order checks the scope, derived journal path, leg, full observed inventory and identity before advancing. A rejected observation can be inspected again without writing. A fresh verification still needs exclusive ownership of the checkpoint. The in-memory claim alone cannot prevent concurrent or repeated startup across processes.

The order publication worker writes an immutable per-step .lrsc checkpoint after publishing the .lrst journal and before reporting READY. It requires exclusive file creation, file force, directory force and exact readback. A failed operation may leave either file and cannot authorize an inventory edit. The lower-level journal-only path cannot confirm a live relocation order.

The caller supplies the trusted world UUID, order UUID, approval, dimension, work bounds and territory independently. The approved order supplies the ordinal for a new move. Startup reads the current ordinal from the order cursor. The versioned checkpoint binds these fields to the journal identity, original slot contents with component fingerprints, destination and ordered temporary storage sites. On cold load, validate the size and CRC32C, reconstruct the plan with the bounded planner and derive the exact outbound or return move. The checksum detects corruption. The host remains responsible for authorization and for preventing stale checkpoint selection. A readable checkpoint alone does not establish that a transfer occurred.

The order's .lrsp cursor records the selected ordinal, physical-save state and checksum of the canonical checkpoint. A separate lock file serializes cold writer operations. The worker atomically replaces, forces and rereads the cursor before reporting READY. After physical verification it checks the exact selection and journal identity under the same writer lock and persists the save state before reporting SAVED. Only the next ordinal of the same plan may replace a physically saved predecessor. A stale verifier cannot move the cursor backwards. A failed sync can leave a visible file. Recovery must repeat physical verification and force the cursor again before advancing. Missing or corrupt state never selects an older checkpoint by scanning files.

The starter relocation session admits one order on its owner thread. Starting the journal checks the active approval, plan, step and directory. Startup lookup uses one detached Foundation SingleFlight operation. Polling does not wait. A failed read retains the same scope and directory for another attempt and blocks new admissions. A held order cannot be replaced with a different one. Closing the session invalidates active work and drains the lookup at shutdown.

The save verifier compares the entire pending checkpoint under the cursor lock. The session also compares the loaded plan, including the final destination and all buffer and slot data, before consuming a recovery proof. Two plans sharing the same current move cannot exchange receipts. The scope includes the world, approval, dimension, work area and territory.

The writer lock covers a single file transaction. The host still owns exclusive lifetime admission for each order and must prevent concurrent world edits. The physical-save flag alone cannot authorize inventory writes, logical completion or removal. Builder tick admission, final retirement of the current checkpoint, startup wiring, partial-save reconciliation, concurrent inventory exclusion and separately authorized block edits remain open. Never replay an uncertain move.

### Saved completion of a scaffolded starter home

After the last permanent placement and the assigned resident's return to the
refuge, the server checks the live footprint and current scaffold claims. It
queues saves for the house's loaded terrain chunks only (at most four); it
does not load missing terrain or synchronously wait on the tick. The existing
construction I/O slot reauthenticates the selected approval and final scaffold
receipt, then verifies every permanent and required-air cell on the native
terrain save lane, before and after the region durability barrier. A missing
chunk, missing roof block or blocked entrance cannot confirm completion. The
owner applies the observation only to the same current order after checking
the resident and live footprint again. This confirms house completion, not
scaffold cleanup, crash replay or support removal. Flat orders that did not
require temporary scaffolds retain their existing completion path.

The resulting exact permanent-complete cursor is published separately from the
installation checkpoint and selected by digest after directory synchronization
and readback. The live order retains this selection only if the final
owner-thread check still passes. It records that the house was complete at
verification time, not that supports can now be broken without rechecking.
An existing or uncertain record does not authorize replay; no support is
removed automatically at this stage.

While placing permanent blocks the builder still needs all the selected
anchored supports. Once the full house is placed and the builder has reached
the refuge, a loaded, permitted air cell at a former support location does
not prevent completion. An occupied, wet, foreign or unavailable location
still cannot stand in for a removed support. This observation does not
advance the scaffold removal cursor or remove anything from the world.


## Active starter-build lifetime

The initial five-minute active-build lease is not a deadline for legitimate material production. While the exact approved quarry remains authorized for this job and its reconciled supply demand still has dispatch work outstanding, the host renews the lease in bounded increments. Each successfully committed paid placement also renews it. This does not renew a job with no valid quarry or no outstanding demand, and it does not relax owner, marker, dimension, worker, depot, route, journal, or per-placement debit checks. A world restart still requires separate recovery verification; an in-memory lease renewal is not evidence of durable restart recovery.
