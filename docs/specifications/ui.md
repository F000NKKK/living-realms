# UI architecture

Status: common contracts, feature boundaries and typed network adapters implemented; custom screen rendering pending.

Java package layout mirrors source directories. `platform.ui` contains loader-independent typed UI contracts and reusable lifecycle infrastructure. Feature packages such as `platform.ui.wand` own actions, state projections, codecs and validation policy. Minecraft-specific payload adapters live in `platform.minecraft.ui.wand`; physical client and loader adapters must not leak into common contracts.

- `UiAction` is an extensible marker; each feature may define its own closed action vocabulary.
- `UiState<A, C>` exposes a ticket, feature-defined context and typed available actions.
- `UiRequest<A>` and `ClientUiSession<A, C, S>` bind intent to the displayed snapshot and prevent repeated clicks before fresh state.
- `UiRefreshQueue<C>` provides bounded coalescing of deferred state publication; the feature validates the connection/context before delivery.
- `UiRequestGate<S, C>` and `UiIngress` are owner-thread server primitives. Each feature chooses its scope, context, lifetime, capacity and admission policy; shared per-connection budgeting across features requires a separate integration decision.
- `WandUiState` uses a dimension context, and `WandUiAction` owns the spatial vocabulary. The wand request/state codecs preserve the existing bounded v1 bytes and payload identifiers.

Future trade, colony and other screens supply their own context types, state records, actions and server authorization. They need no dependency on wand, zone or dimension concepts. Separate feature sessions do not share tickets or pending flags. The existing native wand dialog remains a transitional spatial adapter; move it only when replacing it with the custom screen, rather than widening internal spatial APIs solely for a package move.

No global screen registry, universal widget toolkit, speculative trade implementation or cross-feature routing is introduced. Loader-neutral primitives are reused through composition and generics, not screen inheritance. Server authorization remains mandatory; client availability is only a presentation affordance. A non-spatial trade fixture exercises generic session isolation and scope validation. Existing wire compatibility fixtures and test thresholds are retained. CI and runtime verification pending.

Client session response deadlines are feature-configured in ticks. Timed-out snapshots are unavailable for presentation or submission; a fresh ticket recovers the session without retrying its action. The feature adapter must advance the session once per client tick and validate live context separately from tick advancement.

The ticket gate exposes cooldown-eligible, unspent published scope/context pairs for feature-owned change detection. Features compare authoritative context and coalesce changed snapshots, never refresh unchanged snapshots by polling alone. Retention validates the actual scope, not just the player UUID. Screen lifecycle and close semantics remain feature integration work.

### Visual layout

`platform.ui.layout.UiGridLayout` is a renderer-independent immutable geometry primitive. A feature supplies its own preferred dimensions, item count and viewport; the grid provides cell bounds and scroll limits. `platform.ui.wand.WandUiLayout` is the first concrete consumer and owns the action ordering and sizing policy. The client adapter exposes this projection; actual screens must cache it per snapshot/viewport revision, clip painting and input, and account for localized text. Shared layout contains no wand-specific constants and can be reused for trade offers or colony actions.

### Visual themes

`platform.ui.theme` owns immutable renderer-independent ARGB palettes and GUI-scaled metrics. A theme combines panel/text roles with a complete button state palette. Features inject a theme rather than embedding colors or dimensions; the shared default is a replaceable initial design, not a feature registry. The wand layout receives metrics explicitly and the client adapter provides the selected theme. Input components resolve visual states; rendering, text fitting and interactive widgets are subsequent work.

### Interactive components

`platform.ui.widget.UiActionGrid<A>` composes an immutable action list with grid geometry and transient input state. It emits typed intent rather than invoking feature code. Pointer capture, keyboard focus, scroll and enabled state belong to the controller; visual state maps to the shared theme. The screen maps physical input, renders clipped cells and forwards intent to its feature session. It recreates the controller when a snapshot or viewport changes, so stale pointer capture cannot target a new action. The first concrete consumer is WandUiLayout; no Minecraft dependencies enter the shared controller.

### Screen projection lifecycle

`UiScreenSession<A,C,S>` owns the client-thread lifetime of a single cached grid projection, keyed by snapshot ticket and viewport. Screens explicitly open/close, synchronize before rendering and input, and carry the displayed ticket into feature submission. Old input is disabled on replacement and suspension. The wand adapter connects these operations to its authoritative client session. Actual Minecraft screen events and server subscription closure are separate feature integration work.

### Minecraft rendering

`platform.minecraft.client.ui.render.MinecraftUiRenderer` extracts shared themed panels and action grids through Minecraft 26.3 GuiGraphicsExtractor. It accepts a typed action-to-Component label mapping supplied by the feature, clips the viewport with a balanced scissor, skips offscreen rows and measures formatted text before adding an ellipsis. It has no loader or wand dependency. Actual screen attachment, tooltip behavior and input events remain in the [TODO backlog](../../TODO.md).

WandScreen is the first concrete client-only Screen consumer; WandUiText owns feature labels and snapshot summaries. The common renderer exposes measured left-aligned text in addition to action cells. Screen event and protocol integration remain incomplete; see TODO.

`UiScrollThumb` supplies shared passive scrollbar geometry. The Minecraft renderer draws it outside the action viewport and offers full-text component tooltips. WandScreen uses the same action width for rendering and input, exposes hidden summary rows via the title tooltip, and retains localized labels. Interactive scrollbar dragging, keyboard details and in-game acceptance are tracked in TODO.

The shared action grid now handles independent scrollbar capture and track clicks using the same thumb geometry as the renderer. Screens route scrollbar release before content release, and cancel capture when projection state is disabled or replaced. The scrollbar does not execute domain actions. The owner’s Yog scroll controller is a behavioral reference, not a dependency.

`UiLineScroll` and `MinecraftTextReader` provide a reusable read-only wrapped line viewport. The wand details mode is a local presentation choice, not a feature action or new network session. Mode switches cancel grid capture; physical input is consumed by the details reader rather than dispatching domain actions. Runtime accessibility verification remains in TODO.

### Action feedback

`UiActionFeedback` and `UiFeedbackTracker` separate a bounded request result from a state snapshot. The feature validates the live subscription and correlates the result by original ticket; a refresh alone is not action confirmation. Wand delivery v6 carries optional typed feedback with stable tags. Server and client lifecycle cleanup, detailed reason codes and actual game verification are tracked in TODO.


### Delete confirmation snapshot contract

The nested wand state v2 adds a reserved confirmation bit, valid only for a VIEW target without a draft. The target already carries its ID and revision; no redundant target is serialized. Optional state v7 and request v6 channels isolate this protocol from older peers. The bit alone grants no permission: REQUEST_DELETE and DELETE remain prohibited until the server-owned single-use confirmation and explicit modal controls are wired. See TODO S4.7.6.14.


The server now owns a bounded WandDeleteConfirmation store keyed by player, live scope and exact zone revision. It requires a consumed authoritative action ticket to arm or confirm. A confirmation expires after 300 server ticks, and other accepted actions dismiss it; OPEN can cancel without changing domain state. The custom UI does not yet expose deletion controls. See TODO for modal and integration acceptance.


The confirmation projection exposes only OPEN (labeled Cancel) and the exact target DELETE. The ordinary VIEW projection offers REQUEST_DELETE only without a draft. WandScreen displays a wrapped localized warning and zone identity/revision, defaults focus to cancellation, suppresses modal double-clicks, handles Esc as cancellation, and refuses destructive input unless the entire warning was drawn. Physical grid input is tied to the last painted projection instance, not only the current ticket. Runtime acceptance and finer disabled styling remain in TODO.


### HUD-first interaction (owner revision)

The primary wand interface is moving to a non-pausing in-world HUD without cursor capture. UiCycleSelector and WandHudControls derive bidirectional mode/type intents from authoritative snapshots, leaving networking, actual wheel capture, remappable bindings and HUD rendering to the next tracked increments. Optional detailed inspection and destructive confirmation remain explicit. Visual target: compact rounded translucent cards, subtle depth and restrained accent inspired by modern iOS, not a copied system UI. The former full-window grid is transitional. See TODO S4.7.6.14.5.


HUD_OPEN is a read-only subscription request using a client correlation UUID, not an action ticket. The server issues a distinct authoritative HUD opening and a fresh action ticket. HUD refreshes share the existing recovery path and never invoke Screen creation. HUD scope currently allows only mode/type intents; explicit screen retains destructive confirmation. Client retries opening at a paced interval when holding the wand in gameplay. State v8/request v7 isolate older peers. Scope-loss recovery and runtime checks remain in TODO.


The first in-world HUD uses separate peripheral rounded translucent cards rather than a full-screen menu. Mode/type/status occupy the upper left; planning and layer counts occupy the upper right below an initial effects clearance. Width is limited to one third of the screen and cards are omitted if insufficient space remains above the hotbar. An authoritative mode/type change emits a short localized notification above the hotbar, not on initial acquisition. Rounded geometry is shared; scanlines do not overlap within a fill. Actual F1/layer ordering, adaptive collision avoidance, animation and visual acceptance remain outstanding in TODO.


### Remappable wand selection input

WandKeyBindings centralizes six Minecraft KeyMappings: two held scroll modifiers and four next/previous alternatives. The loader only registers the bindings and forwards scroll events. Default left Ctrl/Alt and K/J/U/Y are provisional; users can reassign through Controls. Opposite keyboard actions cancel and mode takes priority if both families are requested on one tick. In-world scroll is intercepted only for an available authoritative selection gesture; no action is retried while awaiting a new snapshot. Screens/spectators, unavailable gestures and unmodified wheel input retain vanilla behavior. Runtime conflicts, repeat, fractional deltas and all loader verification remain TODO.


Contextual HUD bindings use WandHudControls.resolve to select only actions advertised by the current snapshot. The shared HUD scope allowlist admits ordinary mode/type and non-deletion contextual operations; existing server mode, target, revision and domain checks still apply. G defaults to primary, H to cancel; refresh selected zone and reset layer visibility are assignable but initially unbound. Delete requests and confirmations cannot pass the HUD scope. Cancellation takes precedence when keyboard gestures arrive together. Remaining layer selection, details, hint and runtime acceptance are tracked in TODO.

Selected overlay layers use a client-local ID cursor over the authoritative catalog (V next, previous unbound, B visibility; provisional remappable defaults). The cursor resets on a new session and resolves a removed ID to the first available layer. The HUD displays the selected layer and confirmed on/off value; an ordinary layer change spends the existing ticket and transmits explicit visibility, never a blind toggle. No protocol change or automatic mutation retry. CI and physical gameplay acceptance remain outstanding.

Contextual key hints use the same registered Minecraft KeyMappings as the shared input dispatcher. The left-side secondary card shows only currently available gestures with assigned keys; mode/type prefer a bound wheel modifier, falling back to keyboard mappings, and layer selection uses keyboard mappings. Context actions show their current localized action name. Hints are cached with the HUD projection, refreshed after returning from Controls, hidden during a pending mutation and truncated by the vertical row budget. Physical verification (including language/rebinding and clipping) is pending; this does not add an advanced-screen or destructive shortcut.

Advanced controls are explicitly requested by the remappable N binding. The client sends a fresh opening nonce, the server requires a live HUD scope and issues a new single-use action ticket in an ADVANCED_OPEN delivery. The client accepts only its pending nonce in gameplay, rejects late openings, and re-establishes the HUD after a bounded timeout rather than retrying the advanced request. Existing deletion confirmation remains in the advanced screen. Normal air use does not open a panel after a compatible HUD is established; legacy fallback remains before negotiation or without a HUD scope. Request/state channels are bumped to v8/v9 together. Runtime races and initial fallback acceptance remain TODO.

Peripheral HUD card placement and row budgets use UiPeripheralHudLayout, independent of Minecraft rendering. Side cards remain within the outer thirds, shrink to the available GUI width, and display only rows that fit above the reserved notification gap; the settings card retains its status row. Hints receive remaining left-side space and are omitted during pending actions. Fixed effect and hotbar clearances remain provisional, not dynamic collision detection. Unit geometry tests include threshold cases and viewport sweeps; CI and runtime appearance remain unverified.

Owner screenshot feedback: the previous HUD appeared oversized and nearly opaque. The compact HUD uses a scoped 0.5 transform for cards, text, spacing and notifications, with a matching logical viewport, surface alpha 96/255 (about 38%) and shadow alpha 32/255. The Minecraft GUI scale and advanced screen are untouched; restore the extraction pose even on failure. The resulting effective clearances also shrink, so verify effect/hotbar overlap and pixel-font readability in actual gameplay; configurable HUD scale/opacity remain outstanding.

Owner feedback: the planning card aligns with the settings card at the top edge by default. When at least one active effect requests a visible icon, reserve a provisional 54 vanilla GUI pixels at the top-right, converted into HUD logical coordinates to preserve clearance at half scale. The shared layout accepts a non-negative right inset, clamps to the normal margin, and budgets rows below it. Tests cover alignment, obstacles and large insets. Actual status-effect, scoreboard and mod-overlay collision behavior remains unverified.

HUD notices now use a shared elapsed monotonic time curve: 150 ms fade-in and 400 ms fade-out within the existing two-second lifetime, independent of render frame count. A change of HUD subscription clears comparison state and notices; a temporary missing snapshot does not paint stale content and retains its comparison baseline within that subscription. Minecraft overlays suppress the HUD. Actual registered left/right Ctrl, Alt and Shift mappings get compact localized names; all other keys use vanilla translated names. Font alpha and clipping require physical-client acceptance; settings for timing and opacity remain outstanding.

Owner screenshot follow-up: expand left settings and hint cards to a maximum of 340 HUD logical pixels, right planning card to 270, bounded by 35% and 28% of the viewport respectively. Keep the existing half-scale font and content-driven height rather than covering empty space. The left/right top alignment remains unchanged. The new glass-like surface uses a white tint (alpha 24/255), inset dark surface (36/255) and faint shadow (12/255), with a one-logical-pixel edge. Interior tint/surface composite alpha is about 22%, before shadow. This is alpha compositing, not a true blurred/refractive backdrop. Verify appearance, text contrast and widths in the actual game.

HUD appearance is client-local. The first visible wand HUD loads or creates `config/livingrealms-hud.properties` in the active game directory, with `hud.scale=0.5` (allowed 0.25–1.0) and `hud.panelOpacity=0.22` (allowed 0–1). Restart the client after editing. Malformed individual values restore their own defaults without altering the file; I/O failures use defaults. Opacity controls the combined tint and inset surface; shadow is proportional, text is unchanged. No per-frame I/O or server setting. The game settings screen/live preview, clearance at alternative scales and physical acceptance remain TODO.

Owner hotbar regression (wand in slot 1, select slot 2 then 1): the main-hand check reads the inventory's selected stack directly. Client opening waits three consecutive eligible ticks and retries unanswered read-only HUD opens at 12-tick intervals. A retry may reassert the actual vanilla selected-slot index before the mod request; the server still verifies its own held stack. Context loss closes abandoned subscription/nonces on the same connection. Read-only HUD_OPEN/RECOVER rejected while the wand is not yet server-visible are silent; explicit actions still receive errors. Forty consecutive gameplay ticks with a missing HUD snapshot trigger a fresh subscription rather than endless recovery of a revoked scope. No mutation is retried and no server authorization is bypassed. Physical reproduction and loader acceptance remain outstanding.

HUD appearance editor foundation: UiSlider provides discrete pointer-to-value and keyboard increments with saturated bounds. UiHudPreferencesDraft keeps a private preview transaction and preserves unchanged fractional values. UiHudPreferencesStore saves through an adjacent temporary file and atomic replacement, failing safely if unsupported; WandHudConfig delegates loading and exposes a local save operation. The existing first-load default creation remains non-overwriting. No on-screen settings controls or live preview are wired yet. Unit and temporary-directory tests were added; CI/runtime acceptance remains open.

Foundation audit: expected settings I/O failures use Result<T, UiError> and Unit, with stable StructuredError descriptors; Java I/O/parser exceptions are caught at the adapter boundary. Configuration input is bounded to 16 KiB plus one sentinel byte and its logical input capacity is reserved through LRMS MemoryBudget, released on every read path. This is logical buffer accounting, not an assertion that all JDK parser allocations are off-heap. Client reporting uses the existing Foundation Logger/Slf4jLoggerFactory. External slider/preferences values use typed factories; trusted constructor invariant checks remain. Audit earlier UI codecs, lifecycle and render allocation paths separately, with benchmarks and unchanged acceptance gates.

C2S action/request decoding now validates length, version, tag, identifier and revision with Foundation Result and stable UiError descriptors. The request decodes its nested action directly from the original bounded byte array, avoiding the previous nested array copy. Legacy exception-returning decode adapters are retained for Minecraft StreamCodec and trusted compatibility tests; malformed packets are not authorized. The wire layout/tags are unchanged. S2C state/delivery and encode-side audits remain open. CI #228 exposed a configuration default-creation bug: parent path collisions must not be interpreted as a successful concurrent file creation; handle FileAlreadyExistsException only at the target write. Existing regression test is retained unchanged.

CI #229 passed unit tests and all three loader builds but rejected configuration-store coverage (line 0.9, branch 0.6 versus 1.0). The store now uses an explicit budget dependency and one fixed-capacity input byte array, distinguishes budget admission refusal from oversized files, and accepts an atomic replacement dependency at the JDK boundary. Tests exercise refusal, missing file, invalid syntax, over-limit, existing directory and unsupported atomic replacement; verify reservation release, original file preservation and temporary cleanup. No threshold changes. JMH baselines cover C2S decode and HUD layout reuse; measured results and new coverage acceptance remain pending.

CI #230 report XML pinpointed both missing branches to compiler-generated nullable-resource checks on the already non-null LRMS reservation. All 47 source lines were covered. An explicit finally now releases the reservation without those unreachable checks; all existing failure-path tests remain. S2C state/delivery decoding validates bounded fields, catalog sizes, tags, flags, revisions and ordered bounds with Foundation Result before constructing domain values; delivery decodes its nested state in the original array, and state IDs use the existing array directly. No protocol changes. Exception compatibility bridges remain only for Minecraft's transport contract. New CI and performance measurements are pending.
