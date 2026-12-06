# Living Realms Engineering Guidelines

- Java 25, idiomatic records for immutable value types, composition over inheritance.
- Keep responsibilities local; no giant entity classes or dependency cycles.
- Core code must compile without game classes. Public contracts are explicit and versioned.
- Prefer namespaced identifiers, immutable snapshots, explicit ownership and deterministic seeds.
- Separate simulation time from wall-clock time; profile before optimizing.
- Never access mutable game state from worker threads; validate revisions on commit.
- Model failure and cancellation explicitly. Do not silently duplicate resources or discard saved data.
- Tests accompany domain changes. Dedicated server, client, migration, multiplayer and performance tests are separate gates.
- Avoid direct GPU API calls. Keep client entrypoints isolated.
- Record consequential architecture decisions in ADRs. Use small, coherent commits.
