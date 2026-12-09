# Living Realms repository instructions

Applies to the entire repository. Before changing code, read the reusable project skill:
[Living Realms engineering](.agents/skills/living-realms-engineering/SKILL.md).

- Start with the actual HEAD, `TODO.md`, `docs/roadmap.md`, relevant specifications and current CI. Do not rely on remembered implementation status.
- Foundation, LRMS and ECS are the required shared architecture. No parallel homemade memory manager, ECS, scheduler or error abstraction. Use existing contracts and document justified exceptions.
- Keep Minecraft/loader APIs in platform adapters; reusable algorithms and state belong in common/core. Preserve Fabric, NeoForge and Forge parity.
- Native/OS-specific additions require Linux, Windows and macOS implementations in the same increment, with capability-aware adapters and real OS CI checks. Distinguish OS support from loader parity and disclose unavailable metrics; never fabricate equivalent measurements.
- Unfinished runtime features use Foundation `ExperimentalFeatures` (`livingrealms.experimental`, off by default). Do not introduce independent opt-in flags; diagnostic and hardware capability controls stay separate. Keep stable behavior and all resource/permission checks.
- Pre-stable development: keep only the current experimental persistence/protocol implementation; no backward-format readers, migration scripts or legacy API shims unless the owner explicitly requests them. Reject obsolete versions explicitly without deleting data. Preserve loader/OS support and ECS partition migration.
- Keep localization JSON keys sorted lexicographically; verify equal key sets across locales.
- Keep the current quality gates, add regression tests, update TODO and relevant specifications. Distinguish implemented code, verified CI and actual in-game acceptance.
- Use the user's approved repository workflow. Never start a separate Work/Codex task without permission. Do not force-push, invent CI results or claim background work.
- Advance the playable slice rather than indefinitely optimizing an unmeasured hot path. Current priorities come from the backlog, not this instruction file.

Read the linked skill for allocation, ownership, runtime, network, testing and handoff rules.
