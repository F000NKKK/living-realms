# Whole-shelter planning

The existing canonical journal order and its bounded sequence preflight remain
unchanged. The separate `ShelterBuildPlan` searches for a complete alternative
order before reserving or placing any permanent block. It is not called by
gameplay and does not authorize or modify a journal, inventory, or world.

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
