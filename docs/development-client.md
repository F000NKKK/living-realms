# Development client and Realm Wand smoke test

## Opt-in server diagnostics

At startup Fabric, Forge and NeoForge create `config/livingrealms-debug.properties`
if it is missing. Both switches are off by default. Change the file in the
instance that runs the world (the dedicated server for multiplayer, the local
instance for singleplayer), then restart Minecraft or the server.

- `debug.commands=true` registers the operator-only `/realm diagnostics` command tree.
  Existing ownership and world checks still apply. Example: `/realm diagnostics navigation route 0`.
  No in-game command can enable this setting.
- `debug.messages=true` enables detailed startup, host and world-session
  information, not per-step or per-leg tracing for automatic work. Explicit
  command outcomes and important failures remain visible. In either mode, the
  first error in each recurring runtime category is logged immediately and
  repeats are limited to one entry per minute per category.

Diagnostic groups: `settlement` (inspect or recover an existing crew), `navigation`
(inspect or test routes), `stock` (inspect or manage diagnostic registrations),
and `rail` (survey). There is no in-game switch or legacy top-level alias.
Experimental navigation additionally requires the existing experimental flag.
Create real settlements with the founding blocks; diagnostics cannot create one
without its marker.

This setting does not enable experimental gameplay or change world saves.

Open the repository root in VS Code. Install JDK 25 and make sure `java -version` and `./gradlew --version` use the intended JDK (set JAVA_HOME and PATH if needed). The tracked .vscode files recommend Java and Gradle extensions. The Gradle Wrapper retrieves its pinned distribution; Loom, ModDevGradle and ForgeGradle prepare the selected Minecraft client, libraries, assets, natives and loader dependencies. First run requires internet access; there is no separate install or launcher setup.

## Linux / macOS

```sh
git pull --ff-only origin master
chmod +x gradlew
./gradlew -Pplatforms=fabric :platform:fabric:runClient
./gradlew -Pplatforms=neoforge :platform:neoforge:runClient
./gradlew -Pplatforms=forge :platform:forge:runClient
```

Choose one command, not all three. Replace runClient with runServer for a dedicated development server. On Windows replace ./gradlew with .\\gradlew.bat (PowerShell) or gradlew.bat (cmd). Do not pass --offline on the first run. If a dependency download failed, rerun normally; use --refresh-dependencies only for a suspected stale dependency. Normal subsequent launches reuse Gradle caches.

## VS Code

- Ctrl+Shift+P → Tasks: Run Task → Living Realms: Fabric Client / NeoForge Client / Forge Client (no debugger).
- Run and Debug → Living Realms: Fabric Debug Client / NeoForge Debug Client / Forge Debug Client → F5. Each configuration runs only its corresponding Gradle platform and attaches to port 5005 after JDWP reports readiness. Debug Server configurations work the same way for dedicated servers.
- Default JavaExec debugging suspends the game JVM until attach; if the debug adapter does not attach, use the corresponding Attach to ... JVM configuration once the listening line appears. Close the game or terminate the task to stop its Gradle process; detaching alone may leave the game running.
- All debug configurations intentionally share local port 5005: run only one debug JVM at a time. Normal non-debug clients do not use that port.
- Each loader has separate Client, Server and Build tasks. Core Checks is independent. Read and accept the Minecraft EULA locally before running a dedicated development server. Never commit personal run directories, world saves or logs.
- ModDevGradle automatic IDE run generation is disabled for these two runs: repository-owned configurations use Gradle preparation rather than machine-specific absolute arg-file paths.
- ForgeGradle may generate Eclipse `run*.launch` descriptors in `platform/launchers/forge/` during IDE import (including test runs). They contain local cache and workspace paths and are ignored by Git. Leave them local; VS Code uses only the tracked `.vscode/launch.json` and `.vscode/tasks.json`. Do not force-add generated descriptors.

Terminal debug equivalents (choose one):

```sh
./gradlew -Pplatforms=fabric :platform:fabric:runClient --debug-jvm --console=plain
./gradlew -Pplatforms=neoforge :platform:neoforge:runClient --debug-jvm --console=plain
./gradlew -Pplatforms=forge :platform:forge:runClient --debug-jvm --console=plain
```

Keep JDWP local. Do not expose port 5005 to other machines. The task names and JavaExec debug option follow the loader Gradle plugins; actual interactive launch and F5 must still be verified locally.

## Current release baseline (R1)

All previously gated gameplay (founding blocks, settlement/citizen persistence, marker ownership, management dialogs, surveys/material demand and storage discovery) is now enabled in ordinary launches. Use the ordinary Client or Debug Client task above. Existing experimental tasks remain compatible and reuse the same game directories and archives. No migration or reset is necessary. The independent diagnostic survey GPU path remains dual opt-in: it was not part of the confirmed successful gameplay launch. Historical experimental-only acceptance notes below describe their original implementation stages; R1 supersedes their launch restrictions.

Create a disposable world in ordinary mode, place a capital and dependent marker, inspect and rename them, retry placement, save/reopen, and verify owner protection. Reopen a backed-up experimental world in ordinary mode and verify the same UUIDs, names, population and positions. Check survey/material/storage commands and all three loaders. Existing permission, resource and revision rules still apply. Physical resident projections now exist; verify them, default idle activity and blocked-rest recovery with the [Alpha acceptance checklist](alpha-acceptance.md). The earlier R1 acceptance record predates these implementations.

## First in-game smoke

Create a disposable creative singleplayer world with commands enabled. Use:

```mcfunction
/give @s livingrealms:realm_wand
```

Check the approved B texture. With the wand held, right-click a block, then sneak-right-click another nearby block. Expect selection feedback and a gold preview cuboid. Use:

```mcfunction
/realm create livingrealms:roadway
/realm view
```

Expect a cyan owned-zone outline and translucent fill on each supported loader (verify in game). Keep the zone within the local 16-block interest cube. Test clearing the hand, changing dimension, selecting negative coordinates, and /realm clear. Use /realm inspect with the UUID printed by create, /realm edit <uuid> <revision> <type> after selecting two new corners, /realm update <uuid> <revision>, and /realm erase <uuid> <revision>. Inspect again after each edit to obtain the fresh revision. Erase deletes metadata only. Look into the air and sneak-right-click the wand to cycle Create → View → Edit → Create. In View, block clicks must not change the stored corners; return to Create to see the same preview. Sneak-right-click on a block must still select the second corner in Create/Edit rather than cycle the mode. Confirm each mode message and test both hands. The Advanced UI also provides mode/type/layer selectors; verify mouse selection, R/T/L shortcuts, scrolling and closing without accidental actions.

Verify normal save and quit/reopen in the same world, and autosave after 1200 running server ticks (~60 seconds at 20 TPS). The archive should be in the actual world root as livingrealms-zones.lrzn. Test with a throwaway world, not a valuable save; do not corrupt a real save. The usual run directory is platform/launchers/<loader>/run; logs/latest.log is useful for client startup failures. Record exact commit, loader, JDK, GPU, logs, screenshots and unexpected behavior. Do not claim a visual/runtime pass merely because Gradle build succeeded.

## Wand HUD appearance

After the first visible wand HUD, edit `config/livingrealms-hud.properties` inside the active game directory (for development, usually `platform/launchers/<loader>/run`). Example:

```properties
hud.scale=0.5
hud.panelOpacity=0.22
hud.backdropStrength=0.22
```

Scale range: 0.25–1.0; panel opacity and backdrop strength ranges: 0.0–1.0 (0 opacity hides tint, not text; 0 strength disables HUD blur). Restart the client after editing. Delete the file while the client is closed to regenerate defaults. Verify each loader, invalid values and unchanged world/server data. The in-game appearance settings are available from Advanced UI using P; verify preview, save, reset, cancel and persistence after restart.

## HUD hotbar regression

With a wand in hotbar slot 1, select 2 then 1 using number keys, both slowly and rapidly. Repeat with wheel selection, main/off hand, inventory cursor transfer, drop/pickup, disconnect and dimension change. HUD must hide when neither hand holds the wand and return without inventory interaction or repeated `ui_wand_required` messages; explicit invalid actions must still be rejected. Check dedicated server with latency and each loader, stale/late responses and no duplicated mutations. Record timing and logs if reacquisition still fails. Automated timing tests alone do not prove this runtime bug is fixed.

## Standard mode and compatibility opt-outs (all loaders)

Ordinary client and server launches enable the former experimental runtime
features. No JVM property or special VS Code task is needed. The old named
Experimental launch tasks are retained for existing developer workflows.

For a reproducible compatibility run, set `-Dlivingrealms.experimental=false`
on the game JVM, or use `-Plivingrealms.experimental=false` on a Gradle launch.
To test the ordinary Gizmos fallback without the native survey GPU pass, use
`-Dlivingrealms.experimental.surveyGpu=false` or the matching `-P` option.
The historical backdrop-only and surveySnapshots flags do not override these
settings. Either compatibility switch preserves permission checks, LRMS limits
and resource validation. Loading or mutating an existing save still requires
normal authority and all runtime prerequisites. This default does not register
unconnected construction code or replace physical and persistence checks.

## Local backdrop (S4, enabled by default)

Local backdrop is enabled in ordinary and experimental clients by owner decision after the first in-game visual report. No experimental launch flag is required. Advanced UI panels and scaled gameplay HUD cards request a backdrop; dropdowns are opaque foreground surfaces. HUD backdrop strength is independent of panel opacity; zero strength requests no HUD blur. Verify the effect at HUD scales 25%, 37%, 50%, 75%, 100%, including fractional GUI-scale/window combinations. The settings sample is a separate live scene preview below the settings panel. Verify local blur, world and axis visibility, missing resource fallback, F3+T, resize, open/close, disconnect and shutdown on both OpenGL and Vulkan. The default scene V mapping is inverted (`1-v`) to correct the reported reflection. If a backend instead shows the opposite orientation, use `-Dlivingrealms.backdrop.flipV=false` as a diagnostic override and record the backend and result. Report logs, FPS and actual GPU memory. For driver troubleshooting use `-Dlivingrealms.backdrop.disabled=true` to restore ordinary glass without changing experimental mode. A successful build alone does not establish that the mixin runs or the GPU effects work.

For F3+T and repeated HUD open/close, inspect the `livingrealms:ui/backdrop` log category for `Backdrop targets allocated` and `Backdrop targets retired`. After completed retirement, reservedBytes and activeReservations should be zero; peakBytes must not exceed the 64 MiB logical cap. Reload a changed post-effect JSON in a disposable resource pack and confirm ordinary glass, then remove it/reload and confirm recovery. If no allocation event appears at all with backdrop enabled, check the shader-apply and GuiRenderer mixin hooks, resource format and resource validation. These are diagnostic expectations, not measured acceptance results. Actual GPU/driver memory must be checked independently.

## Cross-loader request origin acceptance

On each loader, verify a fresh join advertises the optional request channel and establishes the HUD after holding the wand. Open Advanced, submit a harmless mode/layer change and disconnect while a refresh is pending; reconnect with the same UUID, open the wand and perform a different action. No old feedback, scope, mutation, HELLO or CLOSE may affect the new session. Repeat with death/respawn, dimension changes, integrated/dedicated server and a client without the optional channel where supported. Test ordinary and experimental modes; network authority is identical. Record client/server logs, loader versions and exact commit. Existing synthetic identity tests do not exercise actual network scheduling.

## Isolated dedicated server smoke (Linux, Windows, macOS)

Read and accept https://www.minecraft.net/eula yourself before running this harness. It never writes EULA acceptance into the ordinary run directory. For example, with JDK 25 and Python 3 installed:

```sh
python3 tools/server_smoke.py fabric --accept-eula --report build/server-smoke-fabric
```

Repeat for neoforge and forge with distinct, nonexistent report directories; add --experimental to exercise the shared flag on the server. It clones the committed HEAD into a private temporary checkout (uncommitted source changes are excluded), writes local-only server properties, uses normal loader Gradle preparation, forwards console stdin, waits for both vanilla and Living Realms readiness, sends save-all flush and stop, requires a successful exit and zero logical world LRMS reservations, checks level.dat, and repeats against the same disposable world. It retains console transcripts and available server logs in the report directory. A failed or timed-out process is terminated by its private POSIX process group on Linux/macOS, or a Windows kill-on-close Job Object. On Windows a gated launcher is assigned before spawning Gradle, and the pinned wrapper JAR is invoked directly to avoid batch argument interpolation. Default startup/shutdown timeouts are 900/120 seconds; tune for cold downloads if needed. Ordinary game worlds are untouched. On Windows use python instead of python3; select the JDK with JAVA_HOME (or PATH). Direct wrapper invocation uses default wrapper heap flags; JAVA_OPTS/GRADLE_OPTS shell parsing is not applied on Windows, so use JVM-supported environment options or Gradle properties.

GitHub Actions → Dedicated server smoke → Run workflow has an explicit accept_eula input (default false) and an experimental input. The three loaders run independently on Linux, Windows and macOS only after the operator accepts the EULA. The ordinary push workflow tests the harness against synthetic child processes; it does not accept the EULA or launch Minecraft automatically. A PASS report verifies dedicated startup, empty-world save/reopen, stop and logical world budget balance. Empty zone archives need not exist because unchanged registries are not dirty. Nonempty zone persistence, real multiplayer, client/Mixin/GPU behavior and physical leak freedom remain separate acceptance requirements.

### Nonempty zone restore variant

```sh
python3 tools/server_smoke.py fabric --accept-eula --seed-zones --report build/server-smoke-fabric-zones
```

The test-only Java fixture calls the real WorldZoneSession create/edit/save APIs to prepare two zones (roadway and residential, revision 3) in the isolated world directory. It verifies coordinates, owner, stale revision refusal and LRMS balance. Both actual server starts must report zones=2, revision=3; the archive's SHA-256 must remain unchanged after each clean save/stop. The manual workflow defaults to this variant; disable seed_zones for the empty-world case. The generator is on the test classpath only and does not add a console command or bypass game authority. This exercises server restoration of a genuine nonempty archive, not in-game creation or a dirty server checkpoint. Those still require a real player scenario. Retained fixture-generation transcript and hash are evidence only when the smoke has actually run.

The nonempty fixture generator exercises dirty asynchronous WorldCheckpoint saves and coalesced latest revisions before server startup. It checks logical staging balance and final restore. This improves the seed generator evidence but does not simulate a connected player or prove actual Minecraft save-event integration.

Smoke evidence is matched on complete log lines and exact marker suffixes (so revision 30 cannot be accepted as revision 3). Each save/stop command captures the transcript offset immediately before dispatch; earlier acknowledgements do not count for that command. Tests cover stale acknowledgements, partial lines and numeric suffix lookalikes. This is fail-closed log validation, not a cryptographically authenticated game event; genuine loader log formats still require runtime confirmation.

Advanced UI acceptance: verify larger 26-GUI-pixel header/action controls, separated selector rows and full-width opaque foreground option list. Open selectors near the top and bottom of the window (prefer below/above, clamped if necessary), verify no underlying label bleed, no click through the row gaps, keyboard/wheel navigation, close outside/Esc and no accidental base-grid actions. Resize to a small viewport and verify clipped lists remain usable. HUD and coordinate form keep the existing compact metrics. User reported corrected backdrop working; repeat on the new build and record loader/backend.

In Advanced → Settings (P), Scale, Opacity and Blur strength are now independent. Test 0/100% blur with constant opacity, then change opacity without changing blur, and verify the separate preview below the settings panel against moving world geometry. Cancel must retain previous saved values, Save must survive restart, and Defaults restores 50%/22%/22%. Legacy files migrate to the previously linked blur strength; malformed or absent strength falls back to validated opacity. The main Advanced glass and foreground dropdown retain their own styling.

HUD settings use the comfortable layout when it fits and automatically fall back to a compact layout on small logical viewports. With the standard font, check 229 GUI pixels high (normal), 228 (compact), 148x167 (minimum compact) and a smaller viewport (warning, Escape remains usable). Verify all slider/keyboard/mouse controls and the preview, resize during a drag to confirm capture cancellation, save and reopen. Physical resolution is not equivalent to GUI-scaled dimensions.

Coordinate editor acceptance: open the form and edit a signed coordinate; resize below the fitting threshold while dragging a label or world axis, then release and restore the viewport. The unfinished drag must roll back, and hidden form keyboard/wheel input must not edit or submit coordinates. Escape remains usable. Repeat while a state request is pending and during a ticket-only refresh; a semantically unchanged draft survives renewal, but a changed target/revision, dimension, mode, selection or corner order invalidates it. Verify the actual applied coordinates and one-use ticket behavior, not just the rendered outline.

HUD settings mixed-input acceptance: hold a slider or button with the left mouse button, use Tab or Shift+Tab to change focus and activate Defaults with the keyboard, then move/release the mouse. The late pointer gesture must not change the reset values or activate Save/Cancel. Repeat with a wheel edit over another slider and a window resize; ordinary uninterrupted slider drag and same-button release must still work. Cancel/Escape discards the whole unsaved draft.

Backdrop retirement acceptance: resize, close the wand UI, change world and reload resources repeatedly; confirm completed retirement reaches zero logical texture reservations before replacement. A normal unsignaled fence must not free textures early. If the driver raises an unexpected polling/cleanup error, glass fallback should remain active and no replacement allocation may occur in that renderer; logical retained charge is intentional when release is uncertain. Collect actual VRAM and driver logs separately. Do not induce driver faults in a valuable world.

Reload regression: with backdrop visible, repeat F3+T with a disposable pack that changes the backdrop graph, then remove the pack and reload. Check that the overridden graph is refused, no stale filtered marker is visible on the observed generation transition, and a valid fresh generation restores blur after old targets retire. Check both OpenGL and Vulkan; a successful static graph test or fake generation test alone is not acceptance.

Renderer shutdown acceptance: repeat client startup/shutdown after using backdrop in the HUD/Advanced UI, including a recent resize or F3+T. Check for no allocation after the renderer starts closing, no repeated retirement after an unexpected fence error, and zero logical reservations after confirmed release. A timeout is not proof of release. Compare physical VRAM and driver diagnostics; a different GuiRenderer instance and device recreation require separate validation.

Renderer replacement: compare aggregate reservedBytes/peakBytes/activeReservations and rendererReservedBytes in backdrop logs. The root limit remains 64 MiB across renderer instances; a new generation must not allocate while a previous reservation is outstanding, even if it would otherwise fit. Confirm successful shutdown/recreation returns root reservations to zero before allocation. A retained uncertain charge may require restarting the client to restore blur; do not interpret retained logical bytes as measured VRAM.

### Offline logical backdrop acceptance

Use a fresh complete client-process log from the new build (not a concatenation of runs). Start with no wand, hold it until blur is visible, switch away and wait for retirement, repeat at least five times, then exit cleanly. Preserve the log and run:

```sh
python3 tools/backdrop_acceptance.py path/to/latest.log --minimum-cycles 5
```

Repeat separately per loader/backend. A PASS requires five balanced logged cycles and no recorded GPU failure/uncertain shutdown, not proof of actual image quality, hardware resource reclamation or manual scenario completion. Older logs without the LRMS text suffix are not accepted. Retain the exact commit, backend, screenshots and independent VRAM measurements separately. The analyzer is read-only and needs no Minecraft account or EULA acceptance.

### Six-case logical acceptance matrix

Collect six independent complete client logs using the same tested commit. In their common directory create manifest.json with a full lowercase 40-character Git SHA and the six entries below (replace the SHA with the tested revision):

```json
{
  "commit": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
  "runs": [
    {"loader": "fabric", "backend": "opengl", "log": "fabric-opengl.log"},
    {"loader": "fabric", "backend": "vulkan", "log": "fabric-vulkan.log"},
    {"loader": "neoforge", "backend": "opengl", "log": "neoforge-opengl.log"},
    {"loader": "neoforge", "backend": "vulkan", "log": "neoforge-vulkan.log"},
    {"loader": "forge", "backend": "opengl", "log": "forge-opengl.log"},
    {"loader": "forge", "backend": "vulkan", "log": "forge-vulkan.log"}
  ]
}
```

From the tested checkout:

```sh
python3 tools/backdrop_matrix.py /path/to/manifest.json --commit "$(git rev-parse HEAD)" > matrix-report.json
```

The report requires five balanced cycles in each log and rejects incomplete matrices, wrong declared commits, duplicate paths/content and failed logical evidence. SHA-256 identifies the exact bytes analyzed; it does not authenticate the commit, loader or GPU backend. Record independent launch/driver information, visual and multiplayer scenario results, and physical VRAM measurements separately. If a backend is unavailable, the matrix remains incomplete; do not relabel an OpenGL run as Vulkan. A passing JSON report is not full S4 acceptance.

Owner Vulkan feedback (2026-12-08): functional rendering reported working. Preserve this positive observation separately from the six-case logical evidence matrix and physical GPU profiling; tested loader/revision and detailed scenarios remain unspecified.

The cross-platform smoke harness has a synthetic descendant-cleanup regression in ordinary CI on each host. Windows assignment failure stops before Gradle launch; no PID-based taskkill fallback is used. A real dedicated-server matrix still requires operator EULA acceptance. Synthetic process supervision is not Minecraft acceptance.

POSIX supervision regression (CI #360, macOS ARM64): group signalling after the original command's parent had exited returned EPERM. The harness now retains a dedicated session/group leader and publishes the actual command exit status atomically in a private temporary directory; it never deliberately signals the PID of a reaped leader. The normal save/stop path remains graceful. Final cleanup uses SIGKILL for the remaining disposable group (including failed runs); a missing supervisor or permission error is a test failure, not silently ignored. Descendants that intentionally leave the private process group remain outside this contract. Windows Job Object handling is unchanged.

### Experimental survey GPU smoke

Use the existing Experimental Debug Client / Experimental Client profile for any loader; no additional flag. Ordinary clients must not queue survey GPU draws. In a disposable world, create a sample/road survey with visible mismatches, hold the wand in View, and inspect `livingrealms:survey/gpu` for `Experimental survey draw queued: instances=...` or the one-time disabled warning. Gizmos remain intentionally visible, so their presence alone does not demonstrate GPU drawing. Verify camera movement at large coordinates, occlusion, resource reload, resize, dimension changes, leaving world, and reentering; compare OpenGL/Vulkan where available. Record exact loader, backend, commit and log. A queued draw is not a completed GPU operation or an FPS measurement; a graphics capture is needed to verify the additional instanced command. Nonblocking retirement may retain a pending generation at process shutdown, and an uncertain driver failure must never allow replacement.

For the diagnostic survey GPU pass, check that the first nonempty `Experimental survey draw queued: instances=...` line includes logical `reservedBytes`, `peakBytes` and `activeReservations`. After lowering the wand, leaving the world or replacing the main target and allowing subsequent render boundaries, expect `Experimental survey resources retired` with `reservedBytes=0`, `activeReservations=0` and `peakBytes` at most 131136 (device and staging only). Resize and reconnect must not queue a replacement generation until retirement is confirmed. A missing retirement line, nonzero balance, disable warning or device hang is an acceptance failure to investigate, not proof of a physical leak. Check OpenGL/Vulkan separately. No additional JVM switch is required.

### Experimental settlement lifecycle smoke (pending real game acceptance)

- Launch existing Experimental Client/Server profiles for each loader, as an operator in a non-spectator mode. At a known free location, preview and place a capital marker; record the ID and automatic bounds. `/realm diagnostics settlement inspect` returns the same ID/revision to the founder. A repeated founding at the same location must refuse overlap; check that spectator founding is refused. Another operator cannot inspect the founder's result. Inspection outside the bounds or in another dimension changes nothing.
- Save/stop/restart, confirm identical ID/revision and bounds; verify world-root `livingrealms-settlements.lrzn`, existing checkpoint logs and zero outstanding LRMS reservations at clean shutdown. Corrupt only a disposable copy and verify experimental startup fails without replacement. Ordinary profiles must not register the commands or open/write the settlement archive. Repeat across Fabric, NeoForge, Forge; record actual results, not just build success.

### Experimental initial citizen crew smoke (pending real game acceptance)

Found a settlement with the capital marker. Expect four initial residents without a second command, and use `/realm diagnostics settlement inspect` as its founder and an operator. Repeat `/realm diagnostics settlement repair_crew` as its founder: the count does not increase. Another operator who is not the founder must be refused recovery. Save/restart experimental world and confirm identical population; inspect the separate `livingrealms-citizens.lrct` archive. In a disposable world, test recovery from a settlement archive saved before the citizen archive using the founder recovery command. No physical NPC is expected yet. Ordinary launch does not load or write the citizen archive. Verify all three loaders and LRMS release on shutdown.

### Founding content smoke (pending real game acceptance)

In each loader, verify recipe book unlock on acquiring amethyst (wand) or emerald (founding markers), craft the three items on a crafting table, confirm output count one, and compare the capital/citadel block faces and item models. Ordinary and experimental worlds both load shared recipes; only experimental creative tab lists founding markers. Break both blocks with a suitable pickaxe and check self-drop. At this stage neither placed marker establishes a polity or grants permissions. Repeat after resource reload and verify dedicated server startup.

### Experimental capital placement smoke (pending real game acceptance)

Craft and place a capital marker as a non-operator survival player in Experimental Launch. On next tick expect one territory and three logical citizens; place a second capital away from the first and expect refusal, no new polity. Place a dependent marker away from occupied territory and expect another settlement; a player with no capital must be refused. Confirm right-clicking an existing block cannot claim it, cancelled placements and unloaded chunks create no settlement, and ordinary launch does not found. Save/restart and verify exact anchors and population; repeated placement at the registered anchor must not create another settlement. Test with Fabric/Forge/NeoForge and explicitly verify cancellation via loader protection events. Block destruction and physical reconciliation are not yet protected, so use disposable experimental worlds.

### Experimental marker mining smoke (pending real game acceptance)

After founding a capital and a dependent settlement, attempt to mine their exact marker blocks in survival and creative as the founder and another player. All attempts must leave the block and registry unchanged; client correction should prevent permanent ghost air. Mine a rejected/unregistered founding marker and ordinary blocks within the territory: normal mining/drop rules apply. Save/restart and repeat. In ordinary launch, founding markers remain normal blocks. Attempt to break a queued marker before its founding tick; no settlement should be created. Repeat on all three loaders. Explosions, pistons, privileged direct edits and deliberate dismantling are not covered by this increment; use disposable worlds.

### Experimental marker explosion and piston smoke (pending real game acceptance)

In each loader, found both kinds of marker and expose them to TNT and creeper explosions in a disposable world. Verify the marker and registry survive, no marker item drops, and adjacent ordinary blocks still follow vanilla explosion rules. Repeat after reload. Destroy an unregistered marker by an explosion and verify vanilla drops/destruction; trigger an explosion between placement and the founding tick and verify no settlement is registered. In ordinary launch both marker blocks retain vanilla explosion behavior. Try normal and sticky pistons pushing and pulling each marker, including unregistered markers in both launch modes: neither should move; ordinary neighboring blocks still follow vanilla rules. Unregistered markers must remain mineable. The prior placement/mining smoke warnings are superseded only for these native paths; direct edits, modded bypasses and dismantling are not covered. No game acceptance has been run for this increment.

### Owner-only marker mining and restoration (supersedes earlier blanket mining refusal)

In experimental launch, found a capital and dependent settlement. As the authenticated founder, mine each marker in survival and creative; ordinary vanilla mining and other mods' denials still apply. As another player, including an operator in creative, mining must be refused. Confirm owner mining leaves the original settlement ID, polity membership, population and territory intact. Restore each marker at the exact original XYZ and dimension with its original item as the founder; no additional crew or settlement is created. Try the other marker kind and a guest placement at the anchor: both must be refused through normal founding items. Repeat after a save/restart, test neighboring ordinary blocks and unregistered markers, and repeat explosion/piston checks. Ordinary launch has no experimental registry loaded. This is not a dismantling feature; direct edits and nonstandard placement bypasses remain unverified. Run on all three loaders.

### Founding marker inspection smoke (F3a)

In experimental launch, right-click each registered marker with an empty main hand as its founder. Check capital/dependent heading, common polity UUID, distinct settlement UUID, territory bounds, revision and logical population. Repeat as a guest: no settlement metadata must be returned. Repeat after reload; reading must not mutate registry, create population or request saves. Unregistered markers and ordinary launch should retain vanilla use; held item interactions and sneak-placement need cross-loader acceptance. No graphical management screen exists yet. For the F2d piston smoke, Minecraft 26.3 uses PushReaction.IMMOVEABLE; recheck all three loader builds after the correction.

### Native settlement overview (F3b; supersedes chat-only marker interaction)

In experimental launch, right-click each registered marker with both hands empty. As owner, expect a capital or settlement overview dialog with logical population, dimension, exact marker coordinates, territory min/max, state and settlement UUIDs, and revision. Close with OK or Escape; game simulation must not pause. Reopen to refresh; there is no auto-refresh. Guest and spectator must not receive the private dialog. Check both hands with held items, unregistered markers and ordinary launch retain normal interaction. Check English/Russian, small GUI dimensions, integrated and dedicated server, and all loaders. The diagnostic command still reports in chat. No edits or custom styled management controls are exposed yet.

### State roster overview (F3c)

Found a capital and dependent settlements in multiple dimensions, and a second player's state. Inspect either owned marker with empty hands; verify capital first, registered dependent locations and per-settlement populations, total logical population and number of settlements including capital. Diagnostic territories and other states must not appear. For a state with more than 12 members, verify the omitted count is accurate and totals include all members. Reopen after founding or reload; no mutation or new population should occur on inspection. Check both languages, narrow GUI and all loaders. This is a capped preview, not yet a paginated directory.

### State and settlement names (F3d)

In experimental launch, stand inside your capital and run /realm state_name Republic and /realm settlement_name Capital City. In a dependent territory run /realm settlement_name Harbor. Reopen the marker overview; state and local settlement names must be distinct. Try guest, diagnostic territory, state rename from dependent territory and invalid/overlong input; no mutation. Save/restart and verify names. Load an existing LRST v1 world (backup first); names initially unset, territories and citizens retained. This increment uses commands rather than editable dialog fields. Test all loaders.

### Named roster and name archive hardening (F3e)

Name the capital and a dependent settlement, reopen either overview, and verify both local names appear alongside positions and populations. Leave another settlement unnamed and check the localized fallback. Reopen after reload; names must remain literal text and other states must remain excluded. Invalid names, malformed stored fields and revision exhaustion are covered by added domain/archive regressions; game acceptance and fresh CI remain pending.

### Native name editor (F3f)

In experimental launch, open a registered owned marker with empty hands while standing inside its territory. Edit the local name and click its save button; reopen and check persistence. Only capital overview exposes the independent state-name input and button. Save closes the dialog; reopen before saving another field. The submission is bound to the displayed settlement UUID and revision and requires current authenticated ownership of that territory. Test a stale revision by changing the name through another command before replaying the old revision-bound command; it must not overwrite. Test wrong UUID, wrong owner, moved player, invalid name, ordinary launch, restart and all loaders. The command can be executed directly by the owner (no extra rights over the existing name command); a missing physical marker does not itself revoke ownership or command rights. Native dialog rendering and command submission still require game acceptance.

### State roster pages (F3g)

Found a state with more than 12 members and inspect an owned marker while inside its territory. Check previous/next buttons, stable capital-first order, all registered rows reachable, and unchanged state-wide totals. Page navigation fetches fresh state and discards unsaved name text. Test an excessive page index, roster changes, guest, moved player, removed marker, unloaded marker and foreign UUID; no chunk may be force-loaded. Check each loader and both languages. The initial interaction is page one; later pages require the same owned territory and loaded correct marker. Game acceptance pending.

### Settlement metadata checkpoint accounting (F3h)

The server staging budget uses WorldSettlementSession.checkpointMemoryBytes; each settlement entry adds 512 logical bytes to the existing zone snapshot charge. No archive format change. A pending save retains its original names; a later rename remains dirty until saved. The v2 reader rejects an encoded name length above 144 bytes before allocating that field; verify old v1 and existing v2 worlds load normally. Test long multilingual names, save/restart, interrupted saves and all loaders. Live metadata accounting and in-game acceptance remain pending.

### Live settlement metadata accounting (F3i)

Experimental world settlement registry uses SettlementRegistry.memoryBytes(capacity), including the spatial index and a conservative 512 logical bytes per admitted slot for anchors and bounded names. Admission is capacity-wide, not per rename. If metadata admission fails after staging the index, release the index and refuse world registry initialization. On close discard retained maps and release both reservations; test repeated shutdown and restored worlds. This is a logical policy allowance, not a measured JVM heap bound. Transient restore and UI graph accounting remain open.

### Initial citizen placement (F2a)

Found a real capital or dependent marker on safe vanilla ground in experimental launch. The initial crew receives distinct logical positions where the loaded terrain probe admits them; feedback shows assigned and remaining. On unsuitable ground, change terrain and retry /realm diagnostics settlement place_crew while inside the owned territory with the correct loaded marker. Repeat after all positions are assigned: no new citizens or movement. Save/restart and check retained coordinates. No visible Minecraft entity is created by this increment. Test permissions, unsupported blocks, unloaded chunks, partial allocation failure and all loaders.

### Visible citizen prototype (F2b)

Found a real marker on safe terrain; ensure logical coordinates via /realm diagnostics settlement place_crew. From the owned territory run /realm diagnostics settlement project_crew after checkpoint completion. Expect up to three tagged, stationary vanilla mannequin proxies, each using its logical citizen UUID. Repeating while entities are loaded should report present, not create another entity. Unload/reload the original chunk and restart, then retry. Test occupied feet, unloaded entity data, foreign UUID/owner, changed terrain and pending checkpoint. No autonomous movement or jobs yet. External relocation into unloaded chunks and independently saved vanilla/ECS crash reconciliation are not supported. Verify in all loaders before enabling by default.

### Stabilization S1 — create-world crash triage

An early F2b mannequin adapter was withdrawn after CI #470 failed to compile on Minecraft 26.3. Existing logical citizen positions, marker blocks and save formats are retained. The reported crash when opening Create New World in an Experimental Client is a separate unresolved runtime failure; build errors are not evidence of its cause. Reproduce in a disposable world with the exact loader and commit, first without experimental, then with experimental, and retain platform/launchers/<loader>/run/logs/latest.log and the newest crash-reports entry. If a custom run directory is used, collect files there. Record the first exception and its Caused by chain, not only Gradle's exit code. Check main menu → Singleplayer → Create New World → creation → save → reopen; compare logs. Do not delete real saves or disable ownership protections to bypass the crash. No client runtime pass is claimed by this patch.

### Stabilization S2 — isolate experimental survey rendering

Use the normal Experimental Client task after updating master; it now enables gameplay without enabling the separate survey GPU pipeline. Verify Singleplayer → Create New World, create a disposable world, place a capital, save and reopen. Compare with ordinary launch. Only after both work, optionally repeat experimental launch with the additional -Plivingrealms.experimental.surveyGpu=true flag to isolate a renderer-specific failure. For all failures retain the exact loader, commit, latest.log and crash report. This opt-in separation preserves the standard Gizmos renderer and does not change archive formats or authorize new gameplay actions. It is not proof of the cause or resolution of the reported crash.

### Stabilization S3 — collect client crash evidence

From the repository root, after reproducing the crash, run `python3 tools/client_crash.py fabric --output client-crash.txt` (replace fabric with neoforge or forge; on Windows use python). For a custom instance use --run-dir pointing to its game directory. The report is local, never uploads automatically, and refuses to overwrite an existing report. It includes a bounded latest.log tail, newest crash-report head, timestamps and checkout HEAD (not proof of the launched artifact). Review private paths, account names, server addresses or tokens before sharing. A crash report older than the last log write may be stale. If the bounded excerpt misses the cause, provide the full relevant log/crash-report after review. Compare command registration begin/complete, world session initialization begin and existing started markers; a crash before world session initialization must not be attributed to settlement restore without evidence. The reported crash remains open pending reproduction and stack trace.

### Stabilization S4 — loader artifact resource checks

After building a loader, run `python3 tools/verify_minecraft_resources.py platform/launchers/fabric/build/libs` (replace loader as needed). The same check now runs on each loader artifact before upload. It checks JSON syntax and duplicate keys, required founding/wand recipes and rewards, loot and mining tags, local model and texture references, localized item/block names and client mixin class presence. It does not validate Minecraft's full codec rules, texture contents, mixin injection targets or runtime compatibility. A PASS is packaging evidence, not proof the Create New World screen works. Continue to capture client crash evidence using the S3 procedure.

### Citizen logical recovery (F2c)

Internal ECS recovery may remove a citizen's assigned coordinates without deleting its identity or settlement membership. No gameplay command invokes this operation yet. Save/reopen retains the unassigned state in the existing archive, and a later placement may assign new coordinates to the same UUID. An idempotent retry must not mark the archive dirty. Physical entity creation remains withdrawn until verified client acceptance; report the Create New World crash separately.

### Stabilization S5 — recipe advancement registry fix

The Fabric 26.3 log supplied by the tester reports No key recipes for all three Living Realms recipe_unlocked criteria, followed by Registry Loading failure before world initialization. Minecraft 26.3 renamed the criterion field to recipes (single namespaced ID or list/tag); migrate the three shared advancement JSON files without changing recipe IDs, unlock rewards or saves. The artifact verifier now checks this project-specific criterion and exact criteria/requirements correspondence. Rebuild and reopen Create New World in experimental mode; create a disposable world and test recipe unlocks. The known parse failure is addressed in source; a successful client run remains necessary to exclude other errors.

### Stabilization S6 — source resource gate parity

The first S5 migration passed packaged resource verification but CI #476 failed the older :modules:core:checkFoundingContent assertion against conditions.recipe. The source gate now checks the 26.3 recipes field, rejects the obsolete key and validates criteria correspondence without relaxing other recipe/model fixtures. The new ECS regression covers a reverse position-component migration refused by a full bounded arena on both heap and native memory. No runtime feature or archive changes in S6; verify CI and retry Create New World locally to confirm the previous fix.

### Citizen placement statistics (F3j)

In ordinary launch open the owned marker overview and check population, assigned logical positions and waiting citizens at both settlement and state scope. Retry placement and reopen to refresh; a blocked initial search must show waiting residents rather than reducing total population. Save/reopen to verify the same counts. These are ECS coordinate assignments, not counts of loaded Minecraft NPCs. Existing paginated member totals remain unchanged. Runtime verification pending.

### Citizen native registration (F2d)

The shared livingrealms:citizen native type is registered on all loaders; a temporary vanilla villager model/texture renderer is registered only on clients. No natural spawns, summon command, separate vanilla entity serialization or loot table. No physical citizens appear yet: creation must come from the authoritative ECS lifecycle in a later increment. Verify normal client startup/create-world/save/reopen and dedicated server startup without client renderer loading. The registered type must have default attributes and renderer without registry errors. This is a registration stage, not a playable NPC feature.

### Railway read-only survey (A2i)

In an owned settlement with its registered marker loaded, hold the realm wand in Create mode and select two rail-level corners over solid terrain. Run `/realm diagnostics rail survey`. The normalized minimum and maximum corners are the two endpoints (not the original click order). Start and goal must fit the local 9x9x5 search window and owned territory; require existing safe vanilla full-block support, three air cells including the rail cell, and a valid rail geometry. The marker is excluded. Test a flat two-cell path, a straight ascent, blocked headroom, out-of-bounds endpoints, and an unavailable chunk. Expected result is rail count/cost or a typed rejection; nothing is constructed and no chunks are forced. Global request cap is one per tick. The diagnostic does not establish third-party protection, dynamic entity clearance or native rail neighbor connectivity. Verify normal client and server on each loader.

### Railway route visualization (A2j)

After a successful /realm diagnostics rail survey, keep the wand held and the selection unchanged. Orange block outlines show the calculated rail cells for up to 200 server ticks (10 seconds at 20 TPS), within the existing local interest volume. The exclusive preview temporarily replaces normal zone/survey outlines; the ordinary overlay returns when it expires or is invalidated. Test route corners/slopes, failed resurvey, changing selection, switching item, leaving settlement/dimension, disconnect and two players. At most 16 concurrent owner previews; no terrain mutation. This is a snapshot, not an assurance the terrain is still clear. Overlay protocol v4 increases the wire cap to 32 outlines; update clients and servers together. No automatic migration or fallback for older overlay channels.

## Alpha 0.1 player-first acceptance (current priority)

Launch ordinary Client, create a disposable world on flat grass/stone with space. Craft a capital block (three gold ingots, five stone bricks, emerald) or use the Living Realms creative tab. Right-click a supported location to preview; sneak-right-click the same location to confirm. Remain in the territory until checkpoint and projection rotation complete. Expect three logical residents and three visible human-shaped projections when safe positions are admitted. The new renderer uses wide humanoid geometry, three original local 64x64 RGBA skins and stable UUID-derived selection, not the vanilla villager texture. Inspect the marker with empty hands; save/reopen, unload/reload, verify consistent appearance and no duplicates. Try dependent marker without a capital (must refuse) and then a valid dependent after capital. No commands should be needed on the successful path. Unsuitable terrain, occupancy or pending checkpoints may delay or prevent projection; automatic recovery/UI improvements remain open. No successful runtime test of the new renderer is claimed. A PNG IHDR check in CI is not a full texture decode or visual acceptance. Use all three loaders before declaring Alpha 0.1 playable.

### Citizen knee and elbow gait smoke

In a disposable flat settlement, found a capital and observe the four native citizens. Use a short diagnostic route with the owner clear of both endpoints. Observe one full walk from the side and a neutral stance before and after it: knees fold only on the swing leg (up to 12°), elbows fold on the forward swing (up to 9°), and the cuffs, hands, trouser hems and soles remain aligned. Compare standing citizens of different ages and verify the elbow walk overlay is inactive while swinging or using an item. Collision, routes, stairs and pickup are not changed by this renderer pass. Run these checks independently on each target loader.

### Citizen stair support is not enabled

The bounded path search can represent one-cell rises and drops, but the Minecraft terrain reader admits only level edges on whitelisted full blocks. The motion sampler and its swept collision check are level-only. On a disposable settlement route, compare supported flat ground with a bottom slab or stair approached from each side. Unsupported elevation must refuse cleanly or use a legal flat detour, never snap, float, or commit a new citizen position. Check blocked headroom and an interrupted/reopened route as separate cases.

Next: keep the authoritative integer navigation cell, derive a separate physical feet height from explicitly allowed, loaded, non-waterlogged vanilla supports, and check a continuous body sweep for ascent, descent and rollback under the same owner/world/territory rules. Verify idle and persisted placement on the same support before enabling a visual step-up pose. Vanilla autonomous navigation is not a substitute: citizen projections disable AI and must stay at the exact authorized motion sample.

Groundwork: the detached terrain view reads vanilla collision voxel shapes from already-loaded chunks. It measures the highest surface covering the small centered contact area in the foot cell or immediately below it, so the support block and physical height stay separate from the archived cell. State readers and shape-coordinate complexity are bounded; fluids, unavailable dependencies and unsupported dynamic queries fail closed. Cache entries live only for one observation. The separate clearance plan allows at most half a block between cardinal neighbors, lifts at the lower end and gives the same swept volumes when reversed. Neither changes native movement.

Read-only native rehearsal (experimental): in a disposable, saved settlement stand clear of both cells and use `/realm diagnostics navigation experimental probe_step <citizen-index> <x> <y> <z>`. Use the integer navigation cell of an adjacent dry surface, not the physical Y. Compare a lower closed trapdoor (3/16), an upper closed trapdoor (target cell above), an open trapdoor and a slab by replacing or toggling the same block; re-run the command after every update. The command reports measured feet Y and the actual standing collision height. Ordinary steps allow rises or drops up to one third of that height (at most half a block). A higher rise can qualify only as a climb, up to 70% of the body height and one block total. It needs two supported hand contacts at the approached edge, clear hand space, and an approach → lift → pull-over body envelope, checked in both directions. Test a dry full-block rise with an adult and a smaller projection; the latter can still pass a suitably low trapdoor. This is a geometric rehearsal, not animation, routing or authorization to climb. The owner and registered marker must be present, a live citizen must be centered at the authoritative start, and both loaded neighborhoods must be available. Test an empty route, an entity in the swept path, a low ceiling, a waterlogged/top slab and a protected block. A clear result checks the full body sweep forward and back; a refusal leaves the same state. The command creates no projection, moves no citizen and changes no archive. Normal walking does not use this command or its results. Resting/reopening on a slab and live rollback still require a separately verified transaction.

Distance-driven gait: compare a side-on continuous capture of the same authorized flat route at two movement rates, then inspect the rest pose. A no-AI/no-gravity route projection may report vanilla OnGround=false; the renderer accepts a loaded full block at integer feet height for that specific projection. This is a render observation, not path or collision authorization. The phase follows observed horizontal travel, is shared by clothing and limb joints, and does not advance across missing ticks, jumps, or while stationary. This is not foot IK, climb animation or a guarantee of zero slip.


Elevation persistence gate: an existing projection is considered recovered only at the exact authoritative rest pose, not merely in its block. A failed or interrupted move discards only the bound transient projection, never teleports back across changed geometry. A fresh projection still requires loaded support, authority and collision validation. LRCT v7 stores the routing cell and a canonical unsigned offset in 1/1024-block units atomically. Older versions are rejected without rewriting. In experimental mode, fractional rows can recreate a projection only after the native adapter resamples loaded and permitted support, matches the saved height exactly, and checks collision and occupancy. When the loaded saved pose is blocked, recovery selects the nearest valid loaded rest within two horizontal cells and one vertical cell of the original. It tries the changed height in the original cell too, excludes occupied and reserved cells, and checkpoints the correction before insertion. It retains the previous logical position while the original support is unavailable or no candidate passes. Interrupted climb phases remain transient; no checkpoint may persist a midpoint.
