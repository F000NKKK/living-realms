# Development client and Realm Wand smoke test

Open the repository root, not platform/fabric, in VS Code. Install JDK 25 and make sure `java -version` and `./gradlew --version` use the intended JDK (set JAVA_HOME and PATH if needed). The tracked .vscode files recommend Java and Gradle extensions. The Gradle Wrapper retrieves its pinned distribution, Loom obtains the Minecraft client, libraries, assets, natives, and Fabric dependencies. First run requires internet access; there is no separate install or launcher setup.

## Linux / macOS

```sh
git pull --ff-only origin master
chmod +x gradlew
./gradlew -Pplatforms=fabric :platform:fabric:runClient
```

On Windows use `gradlew.bat -Pplatforms=fabric :platform:fabric:runClient` (PowerShell: `.\gradlew.bat`). Select only Fabric to avoid configuring other loaders. Do not pass --offline on the first run. If a dependency download failed, rerun normally; use --refresh-dependencies only for a suspected stale dependency. Normal subsequent launches reuse Gradle caches.

## VS Code

- Ctrl+Shift+P → Tasks: Run Task → Living Realms: Fabric Client (no debugger).
- Run and Debug → Living Realms: Fabric Debug Client → F5. The task starts Gradle runClient with --debug-jvm, the Java debug adapter attaches to local port 5005 once JDWP prints its listening line. Default JavaExec debugging suspends the game JVM until attach; if the debug adapter does not attach, use the separate Attach to Fabric JVM configuration once the listening line appears. Close the game or terminate the task to stop its Gradle process; detaching alone may leave the game running.
- Fabric Build and Core Checks are independent tasks. Fabric Server is separate; read and accept the Minecraft EULA locally if launching a dedicated development server. Never commit personal run directories, world saves or logs.

Terminal debug equivalent:

```sh
./gradlew -Pplatforms=fabric :platform:fabric:runClient --debug-jvm --console=plain
```

Keep JDWP local. Do not expose port 5005 to other machines. VS Code task/attach configuration is committed, but actual interactive launch and F5 have not been executed in CI. The runClient task is provided by Loom, not a bespoke game launcher.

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

Expect a cyan owned-zone outline and translucent fill on Fabric. Keep the zone within the local 16-block interest cube. Test clearing the hand, changing dimension, selecting negative coordinates, and /realm clear. Use /realm inspect with the UUID printed by create, /realm edit <uuid> <revision> <type> after selecting two new corners, /realm update <uuid> <revision>, and /realm erase <uuid> <revision>. Inspect again after each edit to obtain the fresh revision. Erase deletes metadata only. Tool mode UI is not implemented yet.

Verify normal save and quit/reopen in the same world, and autosave after 1200 running server ticks (~60 seconds at 20 TPS). The archive should be in the actual world root as livingrealms-zones.lrzn. Test with a throwaway world, not a valuable save; do not corrupt a real save. The usual Loom run directory is platform/fabric/run; logs/latest.log is useful for client startup failures. Record exact commit, loader, JDK, GPU, logs, screenshots and unexpected behavior. Do not claim a visual/runtime pass merely because Gradle build succeeded.
