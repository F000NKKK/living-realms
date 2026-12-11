# LRMS and simulation memory profiling (M9.1)

## Separate three measurement layers

| Observation | Meaning | Not a substitute for |
| --- | --- | --- |
| MemoryBudget.snapshot() | Logical capacity, reserved/effective available bytes, peak and live reservation tokens, including descendants | JVM overhead or resident memory |
| SimulationSession.snapshot() | Owner-side partition, entity, chunk, tracked job and lifecycle state; executor estimates | Quiescence or a release authorization |
| JvmMemorySnapshot.capture() | Process-wide managed heap/nonheap usage and GC collector counters | Native allocations or per-session attribution |

The budget snapshot is coherent under its existing admission monitor; each active token charges exactly once along its ancestor chain, with idempotent release. Counts cannot exceed charged bytes since reservations are positive. Session inspection must run on its owner; registeredPartitions includes every live directory identity (active, draining and unattached). Closed sessions retain the last runtime failure flag and historical peak; passed-in budget may also account for other clients. Worker counters are approximate, not a combined atomic sample. JVM samples are non-atomic and GC counters may be -1 (unsupported). No periodic task, external telemetry or JVM management query is inserted into normal ticks.

## Reproducible profiling protocol

1. Record commit, JDK, OS, CPU, physical RAM, JVM flags, workload, backend, warmup and run duration.
2. Run the existing JMH ECS and partition tasks on the same host for each revision; retain JSON, gc.alloc.rate.norm and analyzer summaries. A normalized allocation score is JVM allocation traffic, not retained bytes.
3. At defined owner-safe boundaries record session/budget snapshots before population, after warmup, after workload and after complete drain. Verify both reserved bytes and active reservations return to the expected baseline; do not require a shared parent budget to be zero.
4. For JVM allocation and GC investigation, start a separate profiling run with JFR, e.g. `-XX:StartFlightRecording=filename=lrms.jfr,settings=profile,dumponexit=true`. Inspect allocation stacks, GC events and old-object samples where available. Do not compare profiled latency directly with an unprofiled run.
5. For HotSpot native-memory accounting, launch with `-XX:NativeMemoryTracking=summary`; use `jcmd <pid> VM.native_memory baseline` then `jcmd <pid> VM.native_memory summary.diff` after comparable workload/drain phases. NMT is optional, adds overhead and does not account for all external/native allocations.
6. On Linux collect process RSS/PSS from `/proc/<pid>/smaps_rollup` at those same phases where permitted. RSS includes shared mappings and retained allocator/heap pages; stable or high RSS is not by itself proof of a leak. Repeat load/drain cycles; compare live allocations, reservations, JFR and NMT trends before attributing a leak.
7. For shutdown, verify no tracked jobs, no retained reader leases, terminated workers and exact budget/token baseline. If closure fails, preserve the session and collect diagnostics; do not force-free live storage.

No physical profiling session has been run as part of this commit. Native physical release, controlled-host throughput and actual Minecraft startup/shutdown still require measurement. M9.2 adds measured kernel improvements and optional SIMD; M9.3 acceptance records remaining evidence.

## Spatial and overlay workload (R5.4)

On the same dedicated host and Java 25 runtime, record the environment and commit, then run:

```sh
./gradlew -Pplatforms=none :modules:core:jmhSpatial :platform:minecraft-common:jmhSpatial --no-daemon
python3 tools/analyze_spatial_jmh.py modules/core/build/jmh/spatial-results.json modules/core/build/jmh/spatial-results.md
python3 tools/analyze_platform_spatial_jmh.py platform/minecraft/common/build/jmh/spatial-results.json platform/minecraft/common/build/jmh/spatial-results.md
```

Keep both raw JSON files and reports per commit. The platform report requires 42 cases; dense index measurements are retained in the raw JSON. The paired checksums compare the same exact results through different APIs. Capture uses three zones per visible candidate (visible, hidden and foreign). The changed-frame fixture can share some equal outlines; partial-frame changes exactly one. Native projection is a synthetic factory wrapper, not actual AABB/GizmoStyle construction. For retained heap, use a separate instrumented process/heap dump after warmup and again after registry close and reference release, compare dominators and LRMS reservation baselines; do not infer retained heap from JMH B/op. Actual Minecraft client/server JFR, NMT and RSS measurements remain separate acceptance work.

### Explicit local spatial lifecycle process

```sh
./gradlew -Pplatforms=none :platform:minecraft-common:profileSpatialMemory --no-daemon \\
  -PspatialProfileZones=10000 -PspatialProfileCycles=3
```

The process reports PID and phases baseline, empty-registry, populated (after warmup), after-workload, closed-reachable and released. It verifies exact local/broad checksums and that the isolated LRMS budget returns to zero bytes/tokens every cycle. Set `-PspatialProfilePauseSeconds=15 -PspatialProfileNmt=true` for a separate diagnostic run with time for external `jcmd` NMT baseline/diff and `/proc/PID/smaps_rollup` readings; use the printed child JVM PID, not Gradle's. Optional `-PspatialProfileJfr=/absolute/path/spatial.jfr` enables JFR. Optional `-PspatialProfileHeapDumps=/absolute/new/directory` creates live HPROF files at each phase (use an empty directory, adequate disk space and a small initial fixture). This is intrusive and can force GC; never combine heap-dump timings with JMH. The closed-reachable phase explicitly retains the closed registry until after the checkpoint, so compare dominators against the populated phase, then the released phase. JVM heapUsed is process-wide and not retained heap. Default cycles/zone count may be increased within the trusted diagnostic bounds of 100 cycles and 100,000 zones; these are spatial zones, not citizens. No actual controlled-host execution is asserted here.

## Backdrop GPU logical balance (S4 / M9 evidence)

Use the offline analyzer described in development-client.md on a fresh complete client log after repeated HUD show/hide, reload and resize. It checks aggregate LRMS event balance and peak, not physical driver allocations. Record actual VRAM with backend-appropriate tooling at matching workload boundaries; compare repeated cycles on the same host. A synthetic parser PASS or a zero logical balance must not be reported as proof of physical leak freedom.

The six-case backdrop matrix report binds logical evidence to a declared full commit and records SHA-256 per log. This is reproducibility metadata, not trusted runtime attestation. Keep GPU driver/backend and physical measurement evidence separately; synthetic matrix tests cannot close M9.

### Automated spatial lifecycle smoke and evidence validation

Ordinary CI now executes the existing headless spatial lifecycle process with 128 zones, three cycles, zero pause and no heap dumps. The process exercises actual registry creation, exact local/broad query checksums, closure and reference release; pipefail preserves Gradle/Java failure. The bounded offline analyzer independently requires one matching header, the baseline and all five ordered phases per cycle, exactly two live index tokens with the same positive charge, a stable peak and zero closed/released reservations. The raw log is retained with the existing JMH artifact bundle. For a separate local run:

```sh
set -o pipefail
./gradlew -Pplatforms=none :platform:minecraft-common:profileSpatialMemory --no-daemon --console=plain -PspatialProfileZones=128 -PspatialProfileCycles=3 | tee spatial-profile.log
python3 tools/analyze_spatial_profile.py spatial-profile.log --zones 128 --cycles 3
```

Use Bash for the pipeline and match the actual workload arguments. Released heap-used values are observations, not retained heap or a pass threshold. The analyzer cannot establish that the log came from a particular binary or that the process exited successfully; retain exit status and exact revision. Synthetic parser tests and the small actual registry smoke do not close controlled-host JFR/NMT/RSS, native/VRAM, Minecraft or 100,000-citizen acceptance.

### Phase-aligned native memory capture (Linux, Windows, macOS)

For a separate diagnostic run, pass an absolute nonexistent output directory whose parent exists:

```sh
./gradlew -Pplatforms=none :platform:minecraft-common:profileSpatialMemory --no-daemon --console=plain -PspatialProfileZones=10000 -PspatialProfileCycles=3 -PspatialProfileNative="$PWD/native-spatial-run"
python3 tools/verify_native_profile.py native-spatial-run --cycles 3
```

The option enables HotSpot NMT summary. At each checkpoint the JVM invokes its own JDK's jcmd (jcmd.exe on Windows), with 30-second command timeout, fresh output directory and raw baseline/summary/diff files. OS resident-memory adapters record Linux /proc/PID/smaps_rollup (RSS and PSS), macOS /bin/ps -o rss= -p PID (RSS in KiB), or Windows PowerShell Get-Process WorkingSet64 (working set in bytes). Use --os linux (default), --os macos or --os windows with verify_native_profile.py. Windows working set is rounded up to KiB in the report; PSS is explicitly N/A on Windows and macOS. These are not identical metrics. Required missing tools, unsupported host, failed commands and missing reports are errors. The verifier checks the expected complete phase file set and valid counters without a leak verdict. The samples are sequential, not atomic; jcmd/NMT themselves perturb memory, and JFR is a separate optional diagnostic flag. CI exercises a tiny 16-zone one-cycle native smoke independently on Linux, Windows and macOS; controlled-host repeated measurements, JFR analysis and physical leak attribution remain outstanding.

CI #356 confirmed the JDK 25 baseline response is "Baseline taken" (from the retained raw report). The native collector and offline verifier now also accept this exact line, alongside "Baseline succeeded"; malformed lookalikes remain invalid. A successful baseline command alone does not establish full native evidence.

On Windows PowerShell use .\gradlew.bat and pass an absolute new directory via "-PspatialProfileNative=$PWD/native-spatial-run", then python tools/verify_native_profile.py native-spatial-run --cycles 3 --os windows. On macOS use the Unix wrapper and --os macos. Ensure the parent directory exists. Actual OS CI and controlled-host comparisons are separate from implementation; unavailable PSS is not a zero value.

### Repeated ECS endurance diagnostics (M9)

```sh
./gradlew -Pplatforms=none :modules:core:profileEcsMemory --no-daemon --console=plain -PecsProfileCycles=2 -PecsProfileJfr=true -PecsProfileNmt=true
```

On Windows use gradlew.bat with the same arguments. This separate Test task runs the existing 100,000-entity primitive workload for each MemoryBackend, two cycles by default (1–10 supported). One test worker repeats the same partition routing, migration, snapshot reduction and drain assertions. The ordinary build still runs one cycle per backend without profiling. Each opt-in cycle emits baseline, populated, after-workload, drained and released logical budget and JVM memory observations; zero reserved bytes and tokens are mandatory at release. The diagnostic task disables its own JaCoCo instrumentation only, not the ordinary coverage gate. Optional JFR writes build/ecs-profile/endurance.jfr under modules/core; NMT writes HotSpot exit statistics to the process output, not phase-aligned physical snapshots. Retain console output and JFR summary; a manual ECS memory diagnostics workflow collects these on Linux, Windows and macOS. No EULA required for this headless test. JFR and NMT perturb execution, and the test fixture's own Java objects contribute to JVM observations. No timing or physical leak pass threshold; controlled-host RSS/PSS/working-set evidence and representative simulation remain open.

### CI separation: shared Core, host operating systems and Minecraft loaders

The Build workflow has independent axes. Core / shared quality gates runs the existing full coverage, mutation, artifact and benchmark checks once on a reference Ubuntu runner; this is not a Linux-specific Core build. The host-platforms matrix runs on real Linux, Windows and macOS runners with fail-fast disabled, compiles the same modules:core source and API, runs Core and minecraft-common functional tests, and performs the matching native memory capture. Windows uses gradlew.bat and Unix hosts use gradlew. Each host uploads separate test and profiling evidence. Minecraft loader builds remain a separate Fabric/NeoForge/Forge matrix using the shared Core Gradle project; they are not operating systems. Host and loader checks are intentionally independent of the shared quality-gate outcome so a Core coverage failure cannot suppress OS diagnostics. No OS-specific Core fork or duplicate runtime is introduced, and this does not establish a full loader-by-OS in-game acceptance matrix.

### Host adapter source boundaries

Core declares HostMemoryDiagnostics only. Gradle projects platform:linux, platform:windows and platform:macos depend on modules:core and implement the existing resident-memory capture capability with their own OS-specific commands or filesystem paths. platform:host-common composes these implementations and selects the actual host, explicitly rejecting unsupported names. The headless spatial diagnostic uses this composition via its JMH classpath; shared bounded command execution and HotSpot NMT remain in the diagnostic coordinator. The game loader artifacts do not package these optional diagnostic adapters. No OS-specific ECS, LRMS or simulation fork is introduced. Java FFM and portable Java file operations remain in Core; future OS-specific capabilities should follow the same dependency direction. Synthetic adapter contract tests and the independent real-host CI matrix verify the split; full game runtime integration and portable directory durability are separate tasks.

Physical source directories are now `platform/os/{linux,windows,macos,host-common}` and `platform/minecraft/common` (shared Minecraft integration sources live separately in `platform/minecraft/shared`). Gradle project names are mapped explicitly in settings.gradle; diagnostic tasks keep their existing command names.
