# UI architecture

Status: common typed contracts and client session implemented; feature packaging and network integration follow.

`platform.ui` contains generic UI contracts and lifecycle infrastructure. Feature packages under it will own state projections, action vocabularies, codecs and validation policy. Minecraft-specific adapters must not leak into common contracts.

- `UiAction` is an extensible marker; each feature may define its own closed action vocabulary.
- `UiState<A, C>` exposes a ticket, feature-defined context and typed available actions.
- `UiRequest<A>` and `ClientUiSession<A, C, S>` bind intent to the displayed snapshot and block repeated clicks before fresh state.

The wand state implements these contracts using its dimension context. Future trade or colony screens can use their own context types without dependencies on wand or spatial concepts. No global widget toolkit or speculative trading implementation is introduced. Server authorization remains mandatory; client availability is only a presentation affordance. A non-spatial trade test fixture checks independent sessions. Existing wire compatibility and test thresholds are retained. The next refactor moves wand implementations to their feature package and moves the reusable server gate and ingress into common UI. CI pending.
