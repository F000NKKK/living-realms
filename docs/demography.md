# Demographic simulation

Living Realms starts every newly founded settlement with two unrelated adult women and two unrelated adult men. Their ages, genomes, lineage and logical positions belong to the authoritative citizen ECS, not the transient Minecraft entities.

## First playable demographic slice

- One simulation day advances after 24,000 active server ticks. The persisted day is independent of vanilla daylight changes. Fractional days are not persisted yet.
- A bounded daily turn inspects at most eight queued births and 32 potential adult pairs.
- Pairing requires the same settlement, complete life and genetic profiles, unrelated ancestry, an available exclusive household link and verified resources.
- A successful conception reserves one place in the birth queue and one future bed in the supply calculation. Gestation lasts 280 simulation days. A mother cannot conceive again for 365 days after the last surviving child's birth.
- A household link is derived from pending births and surviving children's lineage. It is not a separate marriage or relationship component. A pending-only link disappears if its last event is cancelled.
- Each child inherits a deterministic genome. Birth admission and checkpointing are atomic at the logical-record level. The child is placed and projected by a later authorized placement turn.

## Explicit supply-region registration

The temporary operator diagnostic is shared by Fabric, Forge and NeoForge.

1. As the settlement founder and a server operator, enter the settlement with the founding marker available.
2. Hold the realm wand and select a dedicated supply area inside the settlement territory (inclusive volume at most 128 blocks). It must contain both halves of each bed to be counted. Place food items in ordinary chests or barrels dedicated to the settlement. Do not select private or unconsenting players' inventories.
3. Run `/realm settlement_supply_register` using the actual configured command root if it differs.
4. Use `settlement_supply_status` under the same root to inspect the simulation day, population, pending births and verified food/bed counts.
5. Use `settlement_supply_clear` to revoke the grant.

The registration is runtime-only and must be repeated after a restart. At most eight regions may be registered globally in this first slice. The observer never loads chunks, generates loot, removes food, or creates block entities. An offline or unauthorized owner, unavailable cell, incomplete bed, unresolved loot table, removed marker or invalid selection causes the observation to fail closed. A supply region is a deliberate opt-in, not permission inherited from arbitrary zone ownership.

Food is counted as the number of items carrying Minecraft's FOOD component, not nutrition points. The policy requires a bed and seven days of food (three items/day) for every current resident and pending child; conception also includes the proposed child. Delivery includes the already reserved child, not an extra one. This is a conservative availability gate, **not** a consumption, logistics, bed-assignment or ownership simulation.

## Limits and next requirements

The calendar and pending births are stored in the strict LRCT v7 citizen archive. No older archive is automatically migrated. The current ECS uses a single bounded population partition; 100,000-colonist scaling is not implemented. Resource registration and household relations must eventually become explicit durable, permission-aware components. Autonomous food production/consumption, housing assignment, health, death, age-specific physical dimensions, layered appearance and real offline operation are separate unfinished subsystems. Test results are determined by CI; this document does not assert runtime verification.
