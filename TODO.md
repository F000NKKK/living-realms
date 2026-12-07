# Living Realms — TODO

This is the canonical actionable backlog. Specifications and the roadmap retain design details and long-term ordering. Record every known unfinished implementation, integration, defect, workaround and unverified acceptance check here or in a linked, explicitly identified checklist. Do not mark an item complete merely because a contract or a mock exists.

For each development increment, update this file in the same commit, split the active item into concrete subtasks as needed, and retain every unfinished subtask. Record verification separately from implementation. Completed items may be checked and later archived with evidence; do not silently delete open items. CI status is historical at the stated commit, not a live dashboard.

## Current: Realm Wand / custom UI (S4.7.6)

- [x] S4.7.6.10 Typed client/server transport and feature-specific packages; Fabric, NeoForge, Forge.
- [x] S4.7.6.11 Refresh queue, client response timeout, context change detection.
- [x] S4.7.6.12.1 Responsive geometry and layout.
- [x] S4.7.6.12.2 Theme and metrics.
- [x] S4.7.6.12.3 Pure action grid input (7c1bb09).
- [x] S4.7.6.12.4 Pure screen projection lifecycle and wand client adapter (35542cc).
- [x] Latest preceding master 2f947fc: CI run 47786475256 completed successfully (core, Fabric, NeoForge, Forge).
- [x] CI #190–193 individually completed successfully; CI #206 (e654af7, run 47808434581) completed successfully, including ticket-correlated feedback.
- [x] CI #207 (84013e2, run 47818001053) completed successfully.
- [x] CI #208 (90dd2a1, run 47819018574) completed successfully.
- [x] CI #209 passed. CI #210 passed core, NeoForge and Forge; Fabric compile failed on the obsolete FabricItemGroup API. Replaced with FabricCreativeModeTab from creativetab.v1.
- [x] CI #211 (96e3421, run 47827624430) and #212 (e698249, run 47828255300) passed all checks, including Fabric creative-tab fix and HUD protocol.
- [x] CI #213 (9dfc795, run 47841917437) passed all checks.
- [x] CI #214 (0729838, run 47857222852) passed all checks.
- [x] CI #216 (d02852f, run 47862351633) completed successfully, including contextual HUD input and unbound key constant correction.
- [ ] Verify selected-layer HUD controls (CI #217), binding hints (CI #218), and explicit advanced opening; correct failures without lowering thresholds. CI #217–219 all three platform builds passed; core pending at time of this increment. Verify adaptive HUD layout, compact rendering (CI #221 all platform builds passed), alignment (CI #222), and animated notice increment (CI #222–223 all platform builds passed; core pending), wider panels (CI #224), client HUD configuration (CI #225), and hotbar reacquisition fix.
- [ ] S4.7.6.13 Custom Minecraft screen.
  - [x] S4.7.6.13.1 Shared Minecraft renderer: themed panels, buttons, borders, viewport clipping and measured text (implementation).
  - [x] CI #201 (43c337e, run 47801768211) passed core and all loader builds, including existing renderer/screen/network recovery.
  - [ ] Exercise clipped text/buttons in a real screen; measure GUI scaling and add integration tests. Full-label tooltip runtime acceptance remains S4.7.6.13.3.
  - [x] S4.7.6.13.2.1 WandScreen rendering class, status and cached summary, typed action grid, English/Russian initial labels; init/render/removed callbacks implemented, not yet opened by protocol.
  - [x] S4.7.6.13.2.2.1 Passive scroll indicator with bounded shared geometry, full summary via title tooltip, consistent action viewport for paint/hit tests; implementation.
  - [x] S4.7.6.13.2.2.2 Shared scrollbar thumb capture, track click, drag clamping and release; wired Minecraft mouse events; reuse shared minimum thumb size. Implementation.
  - [x] S4.7.6.13.2.2.3 Read-only wrapped details mode: title click / I, Esc return, arrow keys and wheel, full summary and action labels; reusable reader and line-scroll tests.
  - [ ] S4.7.6.13.2.2.4 Verify compact screen, tooltips and scrollbar drag in-game (including outside track, resizing, fresh ticket/disable, zero travel, focus loss); verify details input isolation and wrapping.
  - [x] S4.7.6.13.2.2.5.1 Typed request feedback, bounded envelope, scope-bound deferred server result and matching client tracker; localize accepted/rejected/stale/failed status in screen and details.
  - [ ] S4.7.6.13.2.2.5.2 Verify CI and end-to-end feedback: duplicate/late responses, recovery, failed sends, close/reopen, stale ticket, permissions and mixed versions. Detailed domain-specific reason codes and feedback for pre-admission/no-live-scope rejection remain outstanding; current domain-specific chat messages retained. Generic status does not establish rollback. If refresh contains no matching result, status does not confirm the action. Verify details status placement and keyboard access.
  - [x] S4.7.6.13.3.1 Full localized hover tooltips for title summary, visible summary rows, action labels and status; update recovery status in English/Russian.
  - [ ] S4.7.6.13.3.2 Verify tooltip placement and details wrapping/readability across GUI scales/languages/narrow windows; narration, remappable shortcut and additional integration tests.
  - [x] S4.7.6.13.4.1 Shared WandScreen physical input adapter: pointer move/press/release/drag, scroll, Tab/Shift+Tab and confirmation/Space with held-key repeat suppression; use one panel geometry for painting and hit testing, submit displayed ticket.
  - [ ] S4.7.6.13.4.2 Verify actual mouse/keyboard/resize/Esc/removal behavior on all loaders; test capture cancellation after state/viewport change, lost key release/window focus, double clicks, fractional scrolling and send failure; add integration tests. No per-loader UI duplication.
  - [x] S4.7.6.13.5.1 Explicit opening/refresh delivery envelope (initial v2, superseded by v3), shared client screen opening, refresh-only updates while open; native fallback when custom delivery is refused (implementation, runtime unverified).
  - [x] S4.7.6.13.5.2 Stable session UUID in delivery v3, typed close through request v2, matching-scope ticket revocation and pending publication cancellation; client refreshes require the displayed session ID. Implementation only.
  - [ ] Verify explicit close while a mutation/refresh is pending, old-session close against a newer opening, close transport refusal, late opening races, expiry/idle recovery and same-connection lifecycle; add end-to-end integration tests.
  - [x] Fix Minecraft 26.3 screen access in 0f35ad6 after CI 47790097447 reported compilation errors on all loaders (Gui.screen()/Gui.setScreen()).
  - [x] Session cleanup b7c437a: Fabric, NeoForge and Forge compile successfully in CI 47790874731.
  - [x] CI #201 completed successfully for the latest recovery increment; existing coverage/mutation thresholds retained.
  - [ ] Verify CI #202 (scroll indicator and tooltip: all three loader builds passed, final core checks pending).
  - [x] Diagnose CI #203 (run 47805242476): UiActionGrid branch coverage below required 100%; add regression for track clicks above an existing thumb, exact thumb edges and replacement capture.
  - [x] CI #204 (b33054a, run 47805554720) completed successfully, including restored coverage and mutation gates; thresholds unchanged.
  - [ ] Verify details-reader increment CI #205 and in-game keyboard/mouse transition, held-key suppression, snapshot refresh and resize; no gameplay action from details mode.
  - [x] S4.7.6.13.5.3.1 Explicit connection readiness HELLO over request v3 plus existing state v4 receiver negotiation; shared bounded peer store and unit tests. Native fallback until both directions are confirmed.
  - [ ] S4.7.6.13.5.3.2 Verify custom screen opening and fallback, refresh after Esc, disconnect, respawn, dimension/item change, races, unsupported channels on all loaders; test HELLO timing/admission, capacity exhaustion and mixed versions. No runtime acceptance yet.
  - [x] S4.7.6.13.5.3.3 Rate-bounded HELLO recovery every 100 eligible client ticks until first authoritative state; reset on connection replacement, no mutation retry. Tests added for refusal, lost acknowledgement, cooldown and exceptions.
  - [ ] Verify readiness recovery in-game, including delayed admission and mixed versions. A dedicated capability acknowledgement before first wand use remains a possible optimization; current state delivery is the acknowledgement.
  - [x] Add full HELLO request encoding regression test to cover reserved UUID initialization missed by JaCoCo in CI 47791687306; all three loaders compiled successfully in that run.
  - [x] CI 47793210640 at 51231d9: core coverage, mutation and benchmark gates and all three loader builds succeeded.
  - [x] S4.7.6.13.5.3.4 Session-bound read-only snapshot recovery (RECOVER tag 21), proactive idle renewal and paced timeout/refusal recovery; invalidate displayed ticket until fresh state, retain session dimension independently of snapshot availability. Generic timer and client session regression tests added.
  - [ ] Verify renewal timing and server/client tick skew, expired/closed scope refusal, response loss and recovery in-game; late explicit opening protection and stale response ordering remain outstanding. If scope is gone, close and reopen using the wand; automatic recovery cannot recreate a closed session.
  - [ ] Ensure shared connection-level admission budget before adding multiple UI features.
  - [ ] Wire all intended gameplay actions to UI without requiring diagnostic commands; preserve independent corners, wand-only overlays, approved texture B.
- [ ] S4.7.6.14 Safe zone deletion confirmation.
  - [x] S4.7.6.14.1 Snapshot confirmation flag (VIEW, exact target, no draft), bounded nested state v2 encoding, malformed combinations and compatibility tests; paired optional channels bumped to state v7/request v6. Deletion remains disabled.
  - [x] S4.7.6.14.2 Server-owned bounded single-use confirmation tied to live session, target ID/revision, dimension and 300-tick lifetime; included in ticket context, revoked on close/replacement/mode/selection/layer change and ordinary actions; pure Java gate tests. Server dispatcher rechecks authenticated target and consumes confirmation before mutation. UI affordances remain disabled until modal implementation.
  - [ ] Verify CI #207 and server confirmation increment; add server integration tests including cancellation via OPEN, expired state, scope mismatch, stale ticket, permission/visibility changes and legacy command interactions. Check same-tick external state transitions and close transport failure.
  - [x] S4.7.6.14.3 Modal confirmation projection with only Cancel (OPEN) and DELETE, exact target identity/revision and wrapped localized warning, default cancel focus, explicit Esc cancel, double-click suppression, current painted projection identity guard and unreadable-warning delete guard. Implemented; runtime unverified.
  - [ ] Verify confirmation modal CI, physical input and visible-warning protection: tiny/zero viewports, keyboard focus, double clicks, fresh ticket/resize between paint and input, expiry while pressed, details mode, server cancellation, mixed versions. Improve visual disabled state for unreadable confirmation; current guard rejects destructive intent but may still draw its button as enabled. Add dedicated client integration tests.
  - [ ] S4.7.6.14.4 End-to-end tests on all loaders: stale targets/revisions, permission changes, cancellation, repeat, close/reopen, reconnect, mixed versions/native fallback, persistence; verify actual screen and no block mutation.
- [ ] S4.7.6.14.5 HUD-first wand redesign (supersedes main modal grid; priority before gameplay acceptance).
  - [x] S4.7.6.14.5.1 Shared cyclic selector and feature-scoped mode/type intents derived from authoritative state; test wraparound, active drafts, missing selections and confirmation isolation. No physical input yet.
  - [x] S4.7.6.14.5.2.1 Correlated HUD_OPEN lifecycle message, distinct HUD delivery, client tick request while wand held/no screen, authoritative snapshot and existing ticket/recovery path, server HUD scope permits only mode/type intents. State v8/request v7; codec tests. Implementation, CI pending.
  - [x] S4.7.6.14.5.2.2.1 Owner-reported hotbar 1→2→1 regression: read selected inventory stack directly; settle three client ticks before opening, paced retry after 12 ticks with actual vanilla selected-slot reassertion only after an unanswered request, explicit old-scope close, silent denied automatic lifecycle traffic, abandon missing HUD after 40 ticks and re-open with fresh nonce. Common timing tests; implementation only.
  - [ ] S4.7.6.14.5.2.2.2 Verify HUD subscription lifetime, stale responses, scope loss/reopen recovery, simultaneous explicit screen opening and item/connection changes, pacing and admission. Harden scope revocation and test client/server integration; HUD context actions other than mode/type remain prohibited until wired.
  - [x] S4.7.6.14.5.3.1 Shared rounded rectangle geometry and scanline compositing, separate upper-left mode/type/status and upper-right planning/layers cards; two-second localized change notification above hotbar; bounded width and reserved central view; registered HUD events on all three loaders. Geometry tests; implementation only.
  - [x] S4.7.6.14.5.3.2.1 Pure peripheral HUD layout and row budgeting; reserve notification gap, clip lower-priority rows and keep status; geometry boundary and viewport sweep tests. Implementation only.
  - [x] S4.7.6.14.5.3.2.2 Compact owner-requested visual treatment: 0.5 HUD-only transform, approximately 38% surface opacity and lighter shadow; restore the GUI pose after rendering. Implementation only.
  - [ ] S4.7.6.14.5.3.2.3 Verify compact treatment in actual Minecraft at multiple GUI scales, font raster quality, legibility against bright and dark scenes, hotbar/effect clearance after scaling, and owner acceptance. Verify independently configurable HUD scale and opacity.
  - [x] S4.7.6.14.5.3.2.3.1 Owner-requested top-edge alignment: right card shares left margin unless visible status effects reserve top-right space; convert vanilla clearance to HUD logical pixels, add layout regression tests. Implementation only.
  - [x] S4.7.6.14.5.3.2.3.2 Owner screenshot follow-up: wider asymmetric left/right cards (340/270 logical pixels max), content-based height, central view reserve, lighter translucent glass tint and fine edge; geometry regressions. Implementation only.
  - [ ] S4.7.6.14.5.3.2.4 Verify HUD layer ordering, F1, screen changes, hidden HUD state and runtime appearance across loaders, languages and GUI scales. Avoid collisions with vanilla effects, boss bars, debug, scoreboard, chat and other mods; status-effect clearance is conditional but its height and other fixed clearances are provisional. Verify adaptive row budgets; add dynamic positioning/configuration for actual vanilla and mod obstacles, readable text at narrow widths; verify session-bound notice animation in actual gameplay and recovery. Current visual treatment is layered alpha compositing with pixel-rounded corners, not true backdrop blur, refraction or antialiasing.
  - [x] S4.7.6.14.5.4.1 Register Living Realms key category and six functional bindings on Fabric/NeoForge/Forge; default left Ctrl/Alt + wheel and K/J/U/Y alternatives. Shared dispatcher drains queued clicks, ignores screens/spectators and submits only authoritative mode/type intents. Hook native cancellable hotbar/scroll events; no mixin. Implementation only.
  - [x] S4.7.6.14.5.3.3.1 Shared elapsed-time notice opacity curve (150 ms fade-in, 400 ms fade-out within two seconds), session identity reset and recovery baseline, overlay suppression, compact actual modifier names; pure timing tests. Implementation only.
  - [ ] S4.7.6.14.5.3.3.2 Verify fade, font alpha behavior, pause/F1, missed renders, reconnect, recovery, new subscription, rebind, localization and clipping in game; verify persistent display configuration.
  - [x] S4.7.6.14.5.3.4.1 Client-local HUD properties, validated independent scale/opacity, existing visual defaults, compositing-aware alpha and shared parser tests; implementation only.
  - [x] S4.7.6.14.5.3.4.2.1 Shared discrete slider range, bounded pointer/keyboard mapping, independent HUD draft preserving original values, atomic preferences store and local adapter, unit/temporary-directory tests. Implementation only.
  - [x] S4.7.6.14.5.3.4.2.1.1 Foundation audit: typed UI errors, Result/Unit configuration persistence, Foundation logging adapter, LRMS bounded config input reservation, validated external slider/preferences factories, regression tests. Trusted invariant checks and JDK boundary catches remain; implementation only.
  - [x] S4.7.6.14.5.3.4.2.1.2.1 CI #228 regression: distinguish parent-path collision from existing configuration; typed C2S action/request decoders with Foundation Result, no nested byte-array copy, malformed input/fuzz tests; compatibility exception bridge only for transport. CI #229 unit tests passed, but UiHudPreferencesStore coverage failed (line 0.9, branch 0.6); all loader builds passed.
  - [x] S4.7.6.14.5.3.4.2.1.2.1.1 Cover missing configuration-store paths: injected LRMS budget refusal and atomic replacement capability, existing directory conflict, verify original file and reservation lifetime. Single bounded read buffer, distinct capacity refusal, JMH baselines for C2S and layout cache. CI #230 passed tests and loader builds; exact JaCoCo XML: 47/47 lines, 6/8 branches (two generated nullable-resource checks). Explicit finally closes the non-null Foundation reservation on every path; new CI pending.
  - [x] S4.7.6.14.5.3.4.2.1.2.2.1 Typed S2C state and delivery decoders, bounds/revision/catalog/flags validation before construction, original envelope buffer reused, regression tests; transport bridges retain legacy behavior. CI #231: all loader builds and unit tests passed; configuration store 48/48 lines, 5/6 branches. Remaining branch at input resource close, addressed via explicit non-null DataInputStream construction.
  - [x] S4.7.6.14.5.3.4.2.1.2.2.2 Exact-sized C2S/S2C encoding, direct nested writes, shared ASCII ID writer without transient arrays, typed encoder failures, stable wire tests and JMH encode/decode baselines. New CI pending.
  - [x] S4.7.6.14.5.3.4.2.1.2.2.3 Session audit: retain spent ticket after transport failure, typed submission result at client boundary, reuse immutable published projection and mutate only owner-thread spent flag, reject refresh deadline overflow without disturbing pending entry. Regression tests added; CI pending.
  - [x] S4.7.6.14.5.3.4.2.1.2.2.4 Authorization audit: typed ticket vs stale context rejection; lazy authoritative context capture only after ticket/age/scope admission; unknown/replayed ticket cannot populate feedback slot; allocation-free scope retention checks; Foundation client transport logging. CI #232–233 unit tests passed but delivery encoder adapter coverage failed; add exact error bridge test without lowering gates. New CI pending.
  - [x] S4.7.6.14.5.3.4.2.1.2.2.5 Network admission: LRMS MemoryScope/MemoryBudget and existing PrimitiveLongIntHashMap with full UUID collision resolution, bounded allocation once per server, no per-request HashSet nodes, idle reset skip, close on startup failure and shutdown; collision/reference-model/budget/thread tests and comparative JMH. CI #235 all loader builds and unit tests passed; UiIngress branch coverage below 100%. Full UUID comparison expressed as a single 128-bit equality predicate to remove an impossible short-circuit path. CI recheck pending.
  - [x] S4.7.6.14.5.3.4.2.1.2.2.6 Session storage: reclaim queued refresh contexts immediately after subscription retention, reuse bounded Pending entries across drain/cancel/retain, update pending deadlines in place without replacing records, clear pooled context references, tests for order, scope removal and reuse. CI pending. Java reference storage remains heap-owned; LRMS primitive storage already handles ingress.
  - [x] S4.7.6.14.5.3.4.2.1.2.2.7 Ticket storage: reissue in place, recycle cleared records on close/retain, keep Published snapshots immutable, share owner-confined UiEntryPool with refresh queue (bounded by caller admission), regression tests and JMH ticket churn. CI pending.
  - [x] S4.7.6.14.5.3.4.2.1.2.2.8 Feedback storage: bounded owner-thread UiPendingFeedback using shared pool and typed Result; preserve first outcome per scope, prevent late publication from removing newer feedback, reclaim on scope removal; expire deletion confirmations proactively and rearm in place; skip duplicate peer marking. Regression tests added; CI pending.
  - [x] S4.7.6.14.5.3.4.2.1.2.2.9 Feedback delivery: peek then acknowledge exact feedback identity only after transport submission returns success; catch external sender/capability failures at Minecraft adapter using Foundation Logger. Add combined 256-player session churn test with LRMS accounting and simulated failed delivery, replay denial, stale scope and capacity reclamation. CI pending; no end-to-end network acknowledgement or automatic mutation retry.
  - [ ] S4.7.6.14.5.3.4.2.1.2.2 Audit prior shared UI layout, remaining lifecycle, session load acceptance, render projections and logging; replace expected exception paths with Result/Option, reduce hot-path allocations and use LRMS for owned bulk/scratch storage where justified. Benchmark and retain coverage/mutation gates; no blanket off-heap allocation for scalar UI state.
  - [ ] S4.7.6.14.5.3.4.2.2 Verify config creation, restart, malformed/unwritable files, scale-dependent clearance, language and all loader runtime behavior; add settings screen and live preview. True backdrop blur/refraction remains separate work.
  - [ ] S4.7.6.14.5.4.2 Verify CI and physical Controls menu, conflict/rebinding persistence, modifier key state (especially Ctrl/sprint and Alt/OS), queued/repeated keys, simultaneous inputs, fractional wheel differences, focus loss, pending/absent HUD and other mods. Verify actual assigned binding hints in HUD; current defaults are provisional. Add automated shared input tests, and ensure invalid/unavailable gestures never unexpectedly change held slot.
  - [x] S4.7.6.14.5.4.3.1 Shared HUD gesture resolution and explicit client/server allowlist; primary (G: create, inspect, begin/confirm edit), cancel (H: clear selection/target or cancel edit), refresh target and reset layers (unassigned by default). Unit tests cover available/unavailable affordances and exclude destructive/lifecycle actions. Implementation only.
  - [x] S4.7.6.14.5.4.3.2.1 Selected-layer cursor by catalog ID, cyclic next/previous bindings, explicit authoritative visibility intent, shared HUD scope admission, localized HUD indicator and hotbar notice; pure selection/visibility tests. Implementation only.
  - [ ] S4.7.6.14.5.4.3.2.2 Verify CI and physical layer controls, stale snapshots, catalog changes, scope loss, rebinds, narrow GUI and server authorization on all loaders; improve notice lifetime across recovery.
  - [x] S4.7.6.14.5.4.3.2.3.1 Context-sensitive hints using live Minecraft KeyMapping labels, omit unbound and unavailable actions, compact separate panel with vertical row budget, localized English/Russian; implementation only.
  - [ ] S4.7.6.14.5.4.3.2.3.2 Verify CI and in-game hints on rebind, unbind, language switch, small GUI, mouse mappings, pending state and loader parity. Add physical client tests; keyboard alternatives are shown when scroll modifiers are unbound.
  - [x] S4.7.6.14.5.4.3.2.3.3.1 Remappable advanced-screen request (N), separate correlated opening envelope, live HUD scope gate, bounded pending timeout and no retry of opening, preserve legacy fallback. Existing destructive confirmation remains exclusive to the advanced screen. Codec/policy tests; implementation only.
  - [ ] S4.7.6.14.5.4.3.2.3.3.2 Verify advanced transition, explicit deletion confirmation, lost/late/duplicate opening, disconnect, unrelated screens, context changes, held item, rate limits, stale HUD subscription, mixed versions and all loaders. Add client/server integration tests. No hidden action retry.
  - [ ] S4.7.6.14.5.5 HUD-first workflow.
    - [x] S4.7.6.14.5.5.1 Ordinary air use does not open a screen when live HUD scope exists; remappable advanced shortcut and legacy air-use fallback implemented.
    - [ ] S4.7.6.14.5.5.2 Verify all ordinary operations possible in-world, initial HUD negotiation and scope expiry fallback, startup and late response races. Complete compact advanced settings and destructive confirmation acceptance.
  - [x] S4.7.6.14.5.6 Creative tab definition with wand icon/item and registration on all three loaders; localized title. Implementation only.
  - [ ] Verify creative tab visibility, search, icon, dedicated-server startup and registry compatibility on all loaders; extend tab when new items arrive.
  - [ ] Shared typed select/dropdown, cycle selector and toggle controls; keyboard navigation, popup focus, outside click/Esc, bounded scrolling, disabled state, theme and tests.
  - [ ] Show mode as a single localized HUD selector; reuse shared cyclic selection and optional dropdown in advanced controls.
  - [ ] Show selected zone type as a single HUD selector; reuse for edit draft and extensible catalogs. Optional dropdown only in advanced controls.
  - [ ] Replace show/hide layer action buttons with labeled on/off switches reflecting authoritative visibility; keep reset as secondary action.
  - [ ] Separate settings from contextual primary actions and destructive operations; reduce repeated text and excess empty space, group mode-specific actions, show selection/target status concisely.
  - [ ] Preserve typed actions, ticket binding, pending/disabled behavior, modal deletion, full-label tooltips, details and accessibility; validate layout at narrow and wide GUI sizes in English/Russian.
  - [ ] Verify owner-reported crowded button layout is replaced in actual Minecraft, all loaders; add component tests and screenshots from real runtime.
- [ ] S4.7.6.15 In-game acceptance on all three loaders (client and dedicated server), multiplayer authorization, persistence, GUI scaling, localization, input, overlays, texture, latency, disconnect and lifecycle; record results in development smoke checklist.
- [ ] Theme selection/resource-pack integration: define scope after first working screen; currently only injected default theme.
- [ ] Review and fix known UI edge cases discovered during in-game validation; keep each defect in TODO.

## Foundation / engineering acceptance still outstanding

- [ ] Complete actual client/server startup and shutdown, VS Code F5 and dedicated-server smoke on all loaders; see [development client checklist](docs/development-client.md).
- [ ] Controlled-host JFR/NMT/RSS, sustained latency and resource-leak verification; actual workload benchmarks at 100, 1,000, 10,000 and 100,000 logical citizens before scale claims; see [foundation acceptance](docs/specifications/foundation-acceptance.md).
- [ ] Representative simulation workload and persistent citizens; optional SIMD target-host measurement, scalar default; million aggregate citizens exploratory.
- [ ] Mechanical Java formatter and named-constant lint without false positives; see [Java style guide](docs/engineering/java-style.md).
- [ ] Owner decision on licensing before redistribution.

## Next playable vertical slice

- [x] R5.1 Spatial quality audit: overflow-free volume admission, short-circuit overlap existence query with bounded scan fallback, avoid reindexing same horizontal span or same-dimension large-zone membership; exact arithmetic and index regression tests. CI pending.
- [ ] R5.2 Audit chunk bucket storage, candidate deduplication, LRMS scratch/index memory and measured query/overlay performance.
- [ ] Complete spatial/Realm Wand acceptance above; see [spatial specification](docs/specifications/spatial.md).
- [ ] Knowledge: explicit sample capture and local style storage.
- [ ] Road intelligence: roadway/curb/sidewalk example, generation, preview and approval.
- [ ] Simulation/construction: persistent citizens, bounded event scheduler, physical work crew, materials and construction, save/reload.
- [ ] Playable end-to-end settlement/road scenario with no mandatory commands.
- [ ] Subsequent expansion: virtual citizen LOD, general construction, road network, production, economy, logistics, territory, settlement autonomy, SDK/Create, trade, diplomacy and nations; see [roadmap](docs/roadmap.md) for phase ordering and linked specifications.
- [ ] Release gates: profiling, migration, crash recovery, multiplayer, large-scale performance and licensing.

## Backlog maintenance

Before ending a development increment, reconcile known limitations in changed code, specifications, test reports and user feedback with this list. Link detailed acceptance checklists for larger subsystems. This file records known outstanding work, not a claim that every historical source has already been audited.

## Reference implementations

For unresolved architecture or UI behavior, consult the owner's Yog-Mod-Loader and its mods (Yog-Modlist, HexMod-Yog, Yog-VLSI, Yog-Pipes) as references. Do not introduce a Yog dependency or assume API parity. For scrollbar capture, see Yog-Mod-Loader `rust/crates/yog-ui/src/interaction/scroll.rs` and the Minecraft 26.2 `YogUIScreen` event bridge; Living Realms retains typed Java actions and its own snapshot lifecycle.
