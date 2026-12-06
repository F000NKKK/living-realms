# Extension ecosystem and Living Realms: Create

Status: accepted extension direction; no addon or stable SDK is implemented.

## Extension layers

Data packs register declarative zone types, rules, operations and content. Knowledge packs carry architecture or engineering samples and derived styles with provenance and versions. Integration mods register equipment, capabilities, transport and operation executors. Engine extensions may supply algorithms under explicit runtime contracts. SDK areas include spatial, knowledge, architecture, construction, production, interaction, logistics, population, governance and simulation. Define public interfaces around concrete use cases, not speculative empty APIs.

The core has no Create, JEI or loader dependency. Each integration declares supported game/loader/mod versions, optional/required capabilities, registration lifecycle and failure behavior. Missing or disabled addons must preserve opaque saved data and gracefully disable dependent operations. Cross-loader compatibility is verified separately; a Create port on one loader does not imply parity on others.

## Living Realms: Create

First planned official addon; separately distributed. Integrate Create's real systems, not a parallel machine simulation. Proposed domains: kinetics, engineering, manufacturing, automation, logistics and railways.

- Discover shafts, gears, rotation direction/speed, power and stress limits as supported by the installed version.
- Learn user-marked mechanisms as reusable modules with ports, connections, configuration, energy and performance profiles.
- Plan factories from production demand, validate layouts, reserve resources, construct, commission and monitor real behavior.
- Integrate conveyors, presses, crushing, mechanical hands, storage, filters, saws, packaging and stock/logistics networks when supported.
- Plan rail routes, stations, bridges, tunnels, trains, cargo and passenger schedules, intercity trade. Reuse real Create entities/networks; virtual travel requires an explicit consistency contract.

An example: teach one working sawmill, then request a larger wood-processing facility. Engineering constraints validate connectivity, power and flow; architecture constraints shape the building; construction creates it; commissioning tests the actual installation. No guarantee of automatic arbitrary mechanism synthesis or unloaded simulation without adapter support.

Other optional future integrations: Mekanism, Immersive Engineering, Applied Energistics 2, Farmer's Delight and additional mods via providers.
