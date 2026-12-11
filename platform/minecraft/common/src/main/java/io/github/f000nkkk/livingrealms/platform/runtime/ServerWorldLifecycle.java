package io.github.f000nkkk.livingrealms.platform.runtime;

import java.util.function.Consumer;

import static java.util.Objects.requireNonNull;

/**
 * Shared server composition boundary. Server identity is borrowed, not a second
 * world registry. Callbacks execute on the server owner; cleanup must tolerate
 * partial initialization and explicit retry.
 */
public final class ServerWorldLifecycle<S> {
    private enum Phase { IDLE, STARTING, RUNNING, STOPPING, STOP_FAILED }

    private final ServerSimulationLifecycle simulation;
    private final Consumer<S> openWorld;
    private final Consumer<S> tickWorld;
    private final Runnable saveWorld;
    private final Runnable closeWorld;
    private Phase phase = Phase.IDLE;
    private S server;
    private Thread owner;

    public ServerWorldLifecycle(Consumer<S> openWorld, Consumer<S> tickWorld,
            Runnable saveWorld, Runnable closeWorld) {
        this(new ServerSimulationLifecycle(), openWorld, tickWorld, saveWorld, closeWorld);
    }

    ServerWorldLifecycle(ServerSimulationLifecycle simulation, Consumer<S> openWorld,
            Consumer<S> tickWorld, Runnable saveWorld, Runnable closeWorld) {
        this.simulation = requireNonNull(simulation);
        this.openWorld = requireNonNull(openWorld);
        this.tickWorld = requireNonNull(tickWorld);
        this.saveWorld = requireNonNull(saveWorld);
        this.closeWorld = requireNonNull(closeWorld);
    }

    public void start(S source) {
        requireNonNull(source);
        if (phase != Phase.IDLE) throw new IllegalStateException("Server lifecycle already admitted");
        owner = Thread.currentThread();
        server = source;
        phase = Phase.STARTING;
        try {
            openWorld.accept(source);
            simulation.start();
            phase = Phase.RUNNING;
        } catch (RuntimeException | Error failure) {
            try {
                drain();
            } catch (RuntimeException | Error cleanup) {
                ServerSimulationLifecycle.suppressCleanup(failure, cleanup);
            }
            throw failure;
        }
    }

    public void tick(S source) {
        if (phase == Phase.IDLE) return;
        requireServer(source);
        if (phase != Phase.RUNNING) return;
        simulation.tick();
        tickWorld.accept(source);
    }

    /** Save signals during startup/shutdown never schedule additional work. */
    public void requestSave() {
        if (phase == Phase.IDLE) return;
        requireOwner();
        if (phase == Phase.RUNNING) saveWorld.run();
    }

    public void stop(S source) {
        if (phase == Phase.IDLE) return;
        requireServer(source);
        if (phase != Phase.RUNNING && phase != Phase.STOP_FAILED) {
            throw new IllegalStateException("Server lifecycle transition already in progress");
        }
        drain();
    }

    private void drain() {
        phase = Phase.STOPPING;
        try {
            simulation.stop(closeWorld);
        } catch (RuntimeException | Error failure) {
            phase = Phase.STOP_FAILED;
            throw failure;
        }
        phase = Phase.IDLE;
        server = null;
        owner = null;
    }

    private void requireServer(S source) {
        requireOwner();
        if (server != source) throw new IllegalStateException("Foreign server lifecycle event");
    }

    private void requireOwner() {
        if (Thread.currentThread() != owner) throw new IllegalStateException("Foreign server owner thread");
    }
}
