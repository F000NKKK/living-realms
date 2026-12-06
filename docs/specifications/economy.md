# Economy, production and logistics

Status: accepted direction; economic rules and balances remain proposed.

## Economy

Maintain a resource ledger, inventory index, demand planner, reservations, labor allocation, trade, ownership, budgets and supply chains. Construction and citizen needs create demand. Plan acquisition and production, assign workers, arrange hauling and deliver to authorized consumers. If capacity is inadequate, propose new facilities. The player sets priorities and constraints instead of carrying every resource. Currency and taxation are configurable future systems, not prerequisites for a first colony.

## Production knowledge

Build an operation hypergraph from server recipe registries, tags, equipment adapters, capability/transfer APIs, data packs and explicit knowledge. Each operation describes input/output quantities, alternatives, chance/byproducts where applicable, duration, equipment, energy, skills, preconditions, interaction and execution semantics. Namespaced IDs and registered providers replace a fixed profession/recipe catalog. JEI integration may assist discovery/presentation, but the server must run without it. A recipe alone does not teach a machine's control sequence.

Provider contracts should express discover, validate, plan, execute/observe and failure/recovery. The exact public signatures remain open until real integrations establish requirements. Unsupported blocks are explicitly reported; do not fake arbitrary machine compatibility. Respect inventories, automation permissions, sided access, energy/fluid contracts and addon behavior.

## Logistics

Use shared infrastructure graphs for long-range routing and local pathfinding for final access. Distinguish item, fluid, person and transport modes. Route cost includes capacity, travel, stock, priorities and equipment availability. Production planning must detect cycles, infeasible recipes and bounded search; quantities and conservation are authoritative, not guessed by ML.

## Resource authority

Loaded physical inventories are the authority for physical items. Ledger records location, reservations and in-transit resources, not duplicate stock. Virtual execution requires exclusive authority and a defined reconciliation mechanism; unsupported machines stop while unloaded. Use idempotent transfer IDs, journaled reservation transitions and compensation/recovery on partial failure. Do not promise atomic transactions across arbitrary third-party inventories; reconcile ambiguous outcomes conservatively.
