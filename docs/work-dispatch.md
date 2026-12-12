# First work-site dispatch

Experimental command `settlement_dispatch` under the existing realm command root: an authorized founder holding the realm wand selects exactly one standing cell inside the settlement, then invokes dispatch. The existing bounded ECS population snapshot is inspected once; only placed, idle adults on the same elevation and within the current local path window qualify. Selection uses Manhattan distance and UUID as a deterministic tie breaker. A logical occupant refuses admission. Manual and automatic routes share a destination reservation and the existing motion lease, cancellation, terrain authorization, checkpoint and timeout machinery. The existing walk-cancel command also cancels this route.

No additional worker collection, queue or persistence schema is introduced. This is a work-site staging operation, not a profession assignment, construction, or a claim that the closest worker has a passable path. The current native route engine searches a four-block horizontal window and may reject a blocked path. The owner must remain available, and no work continues automatically after restart. A failed route does not mutate terrain or consume materials. Next: approved construction orders with material reservations, arrival/commit acknowledgement, actual occupation state and work clothing. No changes to the citizen renderer or texture assets are made here.

## Starter house in the Build tab

After assigning a construction barrel, select the house floor and stand on solid ground near the site. **Send builder to site** rechecks the full placement and return schedule, including the temporary scaffolds and the cobblestone needed for the house. It uses a standing cell next to the founder, not the cell occupied by the founder. The nearest eligible, loaded adult must have a verified terrain route to that cell and pass the live first-step collision check. Another click cannot enqueue two routes to the same destination.

The button dispatches the resident using the shared route lifecycle; it does not create a construction order, pay for or place scaffolding, or start building after arrival. **Check construction readiness** still changes nothing. The existing walking limits, timeout and save rules apply. This pass checks the selected worker's walk to the approach, not the worker's individual traversal of a future scaffold.

The staged builder now keeps the exact planned footprint, route order, refuge
and barrel selection until released. The Build tab reports walking or waiting
at the checked refuge. Arrival becomes waiting only after the actual resident
reaches the assigned cell and its new position has been saved. The worker does
not resume idle roaming while waiting (up to two minutes, or until **Release
builder**). Leaving the settlement, losing the marker or refuge, changing the
stock assignment or revising the settlement cancels the intent. Staging is
not persisted on restart and grants no right to take inventory or place blocks.

**Approve and save plan** appears only while the same builder is verified at
the held refuge. The founder must still own the current marker revision and
the assigned barrel must be available and sufficiently stocked. Admission
rechecks the footprint; it does not replace the retained order with a new one.
One bounded off-thread write saves the exact blueprint and ordered route
(or scaffold checkpoint at cursor zero). The owner, worker, revision and
barrel coordinates are published last with the checked schedule identity.
An earlier or uncertain publication is not overwritten. Saving this approval
neither reserves inventory nor places anything, and no files are auto-replayed
when the world opens. A later execution step must independently confirm the
live route, stock, permissions, placement and save evidence.

In a private Fabric world with only Living Realms and its dependencies, the builder can now place the first planned scaffold after approval. Scaffolds are reusable builder equipment: no recipe, drops, or construction stock cost. Permanent house blocks, including the floor, still require cobblestone. Installing the remainder of the house is not active in this version.
