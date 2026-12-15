# Alpha 0.1 — Fabric release acceptance

This is a release gate, not a list of claimed passes. Record the exact commit,
Minecraft/Fabric/JDK versions, build output, and observations for each run. Use a
fresh disposable world with normal settings, no experimental flag and no
diagnostic commands. Prioritize a small, repeatable game loop over adding new
subsystems. Forge and NeoForge remain supported development targets but are not
the first playable-alpha gate.

## Build and installation

- [ ] Build and test using JDK 25: `./gradlew -Pplatforms=fabric :platform:fabric:build`.
- [ ] Install the produced non-development mod JAR with its declared Fabric
  dependencies in a clean Minecraft 26.3 instance; launch and create a world.
- [ ] Confirm no required debug or experimental switches and no client/server
  initialization errors.

## Player-facing loop

- [ ] Obtain founding items and Realm Wand through normal gameplay or the
  creative inventory; establish a capital and inspect its management UI without
  commands.
- [ ] See the initial residents, distinct appearance, independent local walking
  and social activity. No clipping, duplicated residents or stationary crowd.
- [ ] Designate starter supplies and a building site through normal UI. Observe
  actual resource collection, tools, material delivery, scaffolding and house
  completion. No material duplication or mandatory technical repair.
- [ ] Establish a food stock and production area. Observe collection, crafting
  and consumption without repeat commands.
- [ ] Observe residents using completed homes at night and resuming activity
  in daytime. Confirm behavior against actual world daylight, including reload.
- [ ] Block an idle resident's standing cell; verify safe automatic recovery
  without deleting the resident or moving it outside its settlement.
- [ ] Interrupt a building or work route; observe automatic retry or safe
  alternative, preserving items and completed construction.
- [ ] Save and reopen mid-work, then after completion. Verify stable resident
  identities, buildings, inventories, queued jobs and continued activity.

## Release blockers

- Generic transport is not yet a verified autonomous gameplay loop; do not make
  it a required alpha dependency until completion, recovery and custody release
  have passed native tests.
- Passive projection reconciliation, idle walking and home visits now permit
  the authenticated owner to leave the settlement in the trusted private Fabric
  world while remaining online in the same dimension. Test with loaded chunks,
  returning, and world publication; work and food admission remain local.
  Offline/cross-dimension independence and automatic production remain blockers.
- Night rest now reads the native dimension daylight clock rather than the
  session tick. Verify ordinary sunrise, sleep skip, save/reload and paused
  daylight in game; fixed-time/no-skylight dimensions do not schedule night visits.
  Individual beds and adjacent standing positions are reserved for nighttime visits.
  A transient synchronized lying pose renders on the reserved bed; physical
  collision and authoritative position remain at the bedside stance. Verify
  orientation, height, wake transitions, clipping, name tags and hitbox in game.
  The server now checks both loaded bed halves for native occupancy and wakes
  resting residents if a player takes the bed, it is removed, or the resident
  leaves the stance. Sleeping residents do not collect loose items. Native
  sleeping occupancy writes and actual bed-space collision remain open.
- Confirm installed JAR, runtime behavior and reproducible evidence before
  publishing. Resolve licensing before redistribution.

No item above is considered passed solely because unit tests or CI compile.
