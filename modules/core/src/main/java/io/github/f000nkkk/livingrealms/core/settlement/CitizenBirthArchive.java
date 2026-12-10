package io.github.f000nkkk.livingrealms.core.settlement;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.zip.CRC32C;
import java.util.zip.CheckedInputStream;
import java.util.zip.CheckedOutputStream;

import io.github.f000nkkk.livingrealms.foundation.persistence.file.AtomicFile;

/** Cold persistence for one bounded demographic partition. */
public final class CitizenBirthArchive {
    private static final int MAGIC = 0x4c524254;
    private static final int VERSION = 1;

    private CitizenBirthArchive() {}

    public static void save(Path path, List<CitizenBirthEvent> events, int capacity) throws IOException {
        var stable = List.copyOf(events);
        validate(stable, capacity);
        AtomicFile.replace(path, output -> {
            var checksum = new CRC32C();
            var data = new DataOutputStream(new CheckedOutputStream(output, checksum));
            data.writeInt(MAGIC);
            data.writeInt(VERSION);
            data.writeInt(stable.size());
            for (var event : stable) {
                writeUuid(data, event.id());
                writeUuid(data, event.settlement());
                writeUuid(data, event.mother());
                writeUuid(data, event.father());
                data.writeLong(event.conceivedDay());
                data.writeLong(event.dueDay());
            }
            new DataOutputStream(output).writeInt((int) checksum.getValue());
        });
    }

    public static List<CitizenBirthEvent> load(Path path, int capacity) throws IOException {
        try (var input = Files.newInputStream(path)) {
            var checksum = new CRC32C();
            var data = new DataInputStream(new CheckedInputStream(input, checksum));
            if (data.readInt() != MAGIC || data.readInt() != VERSION) {
                throw new IOException("Unsupported birth archive");
            }
            int count = data.readInt();
            checkCount(count, capacity);
            var events = new ArrayList<CitizenBirthEvent>(count);
            for (int i = 0; i < count; i++) {
                try {
                    events.add(new CitizenBirthEvent(readUuid(data), readUuid(data), readUuid(data),
                            readUuid(data), data.readLong(), data.readLong()));
                } catch (IllegalArgumentException | ArithmeticException invalid) {
                    throw new IOException("Invalid birth event", invalid);
                }
            }
            if (new DataInputStream(input).readInt() != (int) checksum.getValue() || input.read() != -1) {
                throw new IOException("Corrupt birth archive");
            }
            validate(events, capacity);
            return List.copyOf(events);
        }
    }

    private static void checkCount(int count, int capacity) throws IOException {
        if (count < 0 || count > capacity) throw new IOException("Invalid birth event count");
    }

    private static void validate(List<CitizenBirthEvent> events, int capacity) throws IOException {
        checkCount(events.size(), capacity);
        var ids = new HashSet<UUID>();
        var mothers = new HashSet<UUID>();
        for (var event : events) {
            if (!ids.add(event.id()) || !mothers.add(event.mother())) {
                throw new IOException("Duplicate birth event or mother");
            }
            if (!CitizenBirthEvent.schedule(event.settlement(), event.mother(), event.father(),
                    event.conceivedDay()).equals(event)) {
                throw new IOException("Noncanonical birth identity");
            }
        }
    }

    private static UUID readUuid(DataInputStream data) throws IOException {
        return new UUID(data.readLong(), data.readLong());
    }

    private static void writeUuid(DataOutputStream data, UUID id) throws IOException {
        data.writeLong(id.getMostSignificantBits());
        data.writeLong(id.getLeastSignificantBits());
    }
}
