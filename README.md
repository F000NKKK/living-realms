# Living Realms

**Build. Teach. Evolve.**

A Minecraft civilization simulation mod focused on player-taught architecture, autonomous settlements, production, infrastructure and evolving nations.

**Authors:** Stimul and F000NK.

## Development baseline

Minecraft 26.3 · Fabric / NeoForge / Forge · Java 25. Upgrade all loaders together after compatibility verification. Create integration is optional and planned.

## Documentation

Start with the [documentation index](docs/README.md), [product vision](docs/vision.md), [architecture](docs/architecture.md), [engineering guidelines](docs/engineering-guidelines.md), [Java Style Guide](docs/engineering/java-style.md) [roadmap](docs/roadmap.md) and [TODO backlog](TODO.md). See [contribution workflow](CONTRIBUTING.md) for development rules. Specifications describe planned behavior, not a claim of implemented gameplay.

## Development

Use JDK 25. Run `./gradlew build` for all platforms and tests, or `./gradlew -Pplatforms=fabric :platform:fabric:runClient` to launch a development client. Select `neoforge` or `forge` to build or run only that adapter. Use `-Pplatforms=none` for core-only tests. On Windows use `gradlew.bat`. For example, `./gradlew -Pplatforms=neoforge :platform:neoforge:runClient` or `./gradlew -Pplatforms=forge :platform:forge:runClient`. Replace `runClient` with `runServer` for a dedicated development server.

Founding markers, settlement ownership, logical citizens, name management, surveys and storage discovery are enabled in ordinary launches. Existing experimental world archives are reused without conversion. The separately opted-in diagnostic GPU survey renderer remains optional; it was not enabled in the successful gameplay startup test.

See [development client and Realm Wand smoke test](docs/development-client.md) for VS Code Run Task / F5, first download, and in-game validation.

Current priority: Alpha 0.1 on Fabric, a command-free founding and settlement-life loop with visible residents. Ordinary idle movement, social activity, voluntary nighttime home visits and idle blocked-rest recovery are enabled by default, using existing owner, terrain and work checks. Schools and manual diagnostic dispatch are not promoted by this change. See the [Alpha acceptance checklist](docs/alpha-acceptance.md) for release blockers. This is an early development project, not a verified playable colony mod yet. Licensing is pending the owner's decision; no redistribution license is granted at this time.
