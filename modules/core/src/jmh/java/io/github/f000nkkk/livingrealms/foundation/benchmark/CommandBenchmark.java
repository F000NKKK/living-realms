package io.github.f000nkkk.livingrealms.foundation.benchmark;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

import io.github.f000nkkk.livingrealms.foundation.diagnostics.DiagnosticContext;
import io.github.f000nkkk.livingrealms.foundation.identity.InvalidRevision;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.messaging.command.Command;
import io.github.f000nkkk.livingrealms.foundation.messaging.command.CommandContext;
import io.github.f000nkkk.livingrealms.foundation.messaging.command.CommandHandler;
import io.github.f000nkkk.livingrealms.foundation.messaging.command.Commands;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.State;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
public class CommandBenchmark {

    private static final int SAMPLE_VALUE = 42;
    private static final UUID ID = new UUID(0, 1);
    private final CommandContext context = new CommandContext(ID, ID,
            DiagnosticContext.root(ID, new NamespacedId("benchmark", "commands")), none());
    private final Change command = new Change(SAMPLE_VALUE);
    private final CommandHandler<Change, Integer, InvalidRevision> handler = (request, ctx) -> ok(request.value());

    private record Change(int value) implements Command<Integer, InvalidRevision> {
    }

    @Benchmark
    public Object direct() {
        return Commands.execute(handler, command, context);
    }

    @Benchmark
    public Object scheduled() {
        return Commands.submit(handler, command, context, Runnable::run).stage().toCompletableFuture().join();
    }
}
