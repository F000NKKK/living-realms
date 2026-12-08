# Living Realms repository instructions

Applies to the entire repository. Before changing code, read the reusable project skill:
[Living Realms engineering](.agents/skills/living-realms-engineering/SKILL.md).

- Start with the actual HEAD, `TODO.md`, `docs/roadmap.md`, relevant specifications and current CI. Do not rely on remembered implementation status.
- Foundation, LRMS and ECS are the required shared architecture. No parallel homemade memory manager, ECS, scheduler or error abstraction. Use existing contracts and document justified exceptions.
- Keep Minecraft/loader APIs in platform adapters; reusable algorithms and state belong in common/core. Preserve Fabric, NeoForge and Forge parity.
- Keep the current quality gates, add regression tests, update TODO and relevant specifications. Distinguish implemented code, verified CI and actual in-game acceptance.
- Use the user's approved repository workflow. Never start a separate Work/Codex task without permission. Do not force-push, invent CI results or claim background work.
- Advance the playable slice rather than indefinitely optimizing an unmeasured hot path. Current priorities come from the backlog, not this instruction file.

Read the linked skill for allocation, ownership, runtime, network, testing and handoff rules.
