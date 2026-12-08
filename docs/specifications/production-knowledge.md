# Production, block interaction and citizen recipe knowledge

Status: owner requirements and proposed architectural boundaries; not implemented. See the roadmap and TODO for ordering.

## Vanilla coverage and extension API

Citizens should be able to interact with all vanilla blocks according to their actual capabilities. Passive blocks and decorative blocks have placement/inspection semantics, not invented production recipes. Maintain a coverage inventory by vanilla registry ID with supported operations, explicit exclusions and reasons. Initial production adapters cover crafting tables, chests/inventories, furnaces and stonecutters; expand to other vanilla workstations and block mechanics. Use a public loader-neutral extension contract so external mods can register capabilities for their own mechanisms without patching citizen AI. Create integration follows the same contract.

## Authoritative recipes and discovery

The server's Minecraft recipe manager, recipe types, datapack data and applicable unlock criteria are the source of truth. Do not maintain a second handwritten recipe database. Use stable namespaced recipe identities and reload generations; validate recipe availability and ingredients again at execution. Distinguish the catalog of possible recipes, a citizen's acquired recipe knowledge, required station capability and resource availability.

Acquiring resources should unlock appropriate recipes for a citizen in a player-like manner. Map vanilla discovery conditions where applicable; exact behavior for advancement criteria that depend on players requires a gameplay decision rather than silent global unlock. Knowledge is persistent and tied to logical citizen identity, not to transient Minecraft entity instances. Citizens can share knowledge with each other and use libraries as durable communal teaching/storage infrastructure. The precise teaching costs, sharing permissions, library UI and progression rules are open design items.

## Execution and engineering constraints

Plan work from known recipes and available station capabilities; reserve materials, then use an authorized real block/inventory interaction. Honor input quantities, item components, container remainders, output space, fuel, duration and native mechanism semantics. Recheck world identity, block revision, recipe generation and access at owner-thread commit. Cancellation, unload, recipe reload and failed execution must not duplicate or silently consume items. No fake player requirement or automatic support for arbitrary custom blocks is assumed.

Reuse Foundation typed identities/results/registries, LRMS bounded storage and lease contracts, ECS generational identities and bounded detached planning. Loader-specific registration is isolated; common code must not depend on Minecraft classes. Share immutable recipe definitions rather than cloning the catalog per citizen. Select and benchmark a bounded representation of knowledge and library membership before committing to 100,000-citizen scale.

## Acceptance

- Inventory vanilla registry coverage and explicit unsupported operations.
- Test crafting, storage, furnace fuel/time and stonecutting with real inventories, recipe reload, datapacks and component/remainder cases.
- Test discovery, persistence, library sharing, authorization, duplicate prevention, cancellation and reload on all three loaders.
- Supply a documented extension example and a contract test for a third-party mechanism.
- Measure logical memory and runtime cost before claiming population scale.

These requirements extend the future production stage; finish the current spatial/road/construction playable slice first. No new runtime module or public API is shipped by this specification.
