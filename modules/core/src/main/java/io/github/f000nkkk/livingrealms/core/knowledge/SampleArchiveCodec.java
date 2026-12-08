package io.github.f000nkkk.livingrealms.core.knowledge;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.TreeMap;
import java.util.zip.CRC32C;

import io.github.f000nkkk.livingrealms.core.spatial.SpatialZoneRecordCodec;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Some;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/** One bounded LRKS v1 sample. CRC32C detects accidental corruption, not authentication. */
public final class SampleArchiveCodec {

    private static final int MAGIC = 0x4c524b53; // LRKS
    private static final int VERSION = 1;
    private static final int HEADER_BYTES = 2 * Integer.BYTES;
    private static final int FOOTER_BYTES = Integer.BYTES;
    public static final int MAX_BLOCKS = 4096;
    public static final int MAX_PALETTE = 256;
    public static final int MAX_BYTES = 8 * 1024 * 1024;

    public enum ArchiveError {
        LENGTH, MAGIC, VERSION, CHECKSUM, LIMIT, INVALID_DATA, MEMORY_CAPACITY
    }

    private SampleArchiveCodec() {}

    /** Caller owns the returned bytes. All palette entries originate in validated samples. */
    public static Result<byte[], ArchiveError> encode(BlockSample sample) {
        requireNonNull(sample);
        var palette = sample.palette();
        int count = sample.blockCount();
        if (count > MAX_BLOCKS || palette.size() > MAX_PALETTE) {
            return err(ArchiveError.LIMIT);
        }
        try {
            var output = new ByteArrayOutputStream();
            var data = new DataOutputStream(output);
            data.writeInt(MAGIC);
            data.writeInt(VERSION);
            SpatialZoneRecordCodec.write(data, sample.source());
            data.writeInt(palette.size());
            for (var state : palette) {
                data.writeUTF(state.block().toString());
                data.writeInt(state.properties().size());
                for (var property : new TreeMap<>(state.properties()).entrySet()) {
                    data.writeUTF(property.getKey());
                    data.writeUTF(property.getValue());
                }
            }
            data.writeInt(count);
            for (int i = 0; i < count; i++) {
                data.writeByte(sample.paletteIndexAt(i));
            }
            byte[] payload = output.toByteArray();
            data.writeInt(checksum(payload, payload.length));
            return ok(output.toByteArray());
        } catch (IOException invalid) {
            // Existing shared provenance codec and JDK stream API are exception-based boundaries.
            return err(ArchiveError.INVALID_DATA);
        }
    }

    /** Verify the entire frame before parsing or reserving any sample storage. */
    public static Result<BlockSample, ArchiveError> decode(byte[] bytes, MemoryBudget budget) {
        requireNonNull(budget);
        if (bytes == null || bytes.length < HEADER_BYTES + FOOTER_BYTES || bytes.length > MAX_BYTES) {
            return err(ArchiveError.LENGTH);
        }
        int payloadLength = bytes.length - FOOTER_BYTES;
        if (ByteBuffer.wrap(bytes).getInt(payloadLength) != checksum(bytes, payloadLength)) {
            return err(ArchiveError.CHECKSUM);
        }
        var data = new DataInputStream(new ByteArrayInputStream(bytes, 0, payloadLength));
        try {
            if (data.readInt() != MAGIC) {
                return err(ArchiveError.MAGIC);
            }
            if (data.readInt() != VERSION) {
                return err(ArchiveError.VERSION);
            }
            var source = SpatialZoneRecordCodec.read(data);
            int size = data.readInt();
            if (size <= 0 || size > MAX_PALETTE || !source.definition().bounds().fitsVolume(MAX_BLOCKS)) {
                return err(ArchiveError.LIMIT);
            }
            var palette = new ArrayList<SampleBlockState>(size);
            for (int i = 0; i < size; i++) {
                var state = readState(data);
                if (!(state.ok() instanceof Some<SampleBlockState>(var value))) {
                    return err(ArchiveError.INVALID_DATA);
                }
                palette.add(value);
            }
            int count = data.readInt();
            if (count != source.definition().bounds().volume() || count != data.available()) {
                return err(ArchiveError.INVALID_DATA);
            }
            var indices = new int[count];
            for (int i = 0; i < count; i++) {
                indices[i] = data.readUnsignedByte();
            }
            return BlockSample.restore(source, palette, indices, MAX_BLOCKS, MAX_PALETTE, budget)
                    .mapErr(error -> error == BlockSample.RestoreError.MEMORY_CAPACITY
                            ? ArchiveError.MEMORY_CAPACITY : ArchiveError.INVALID_DATA);
        } catch (IOException invalid) {
            return err(ArchiveError.INVALID_DATA);
        }
    }

    private static Result<SampleBlockState, ArchiveError> readState(DataInputStream data) throws IOException {
        var parsed = NamespacedId.parse(data.readUTF());
        if (!(parsed.ok() instanceof Some<NamespacedId>(var id))) {
            return err(ArchiveError.INVALID_DATA);
        }
        int count = data.readInt();
        if (count < 0 || count > SampleBlockState.MAX_PROPERTIES) {
            return err(ArchiveError.INVALID_DATA);
        }
        var properties = new HashMap<String, String>();
        for (int i = 0; i < count; i++) {
            var name = data.readUTF();
            var value = data.readUTF();
            if (properties.putIfAbsent(name, value) != null) {
                return err(ArchiveError.INVALID_DATA);
            }
        }
        var state = new SampleBlockState(id, properties);
        return state.fitsMetadata() ? ok(state) : err(ArchiveError.INVALID_DATA);
    }

    private static int checksum(byte[] bytes, int length) {
        var crc = new CRC32C();
        crc.update(bytes, 0, length);
        return (int) crc.getValue();
    }
}
