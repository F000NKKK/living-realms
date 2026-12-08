package io.github.f000nkkk.livingrealms.core.spatial;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Shared stable provenance record; envelope integrity belongs to the archive codec. */
public final class SpatialZoneRecordCodec {

    private static final int MAX_IDENTIFIER_LENGTH = 255;

    private SpatialZoneRecordCodec() {}

    /** Exact v1 record size; canonical resource identifiers contain only ASCII characters. */
    public static Option<Integer> encodedSize(SpatialZone zone) {
        int dimension = identifierLength(zone.definition().dimension());
        int type = identifierLength(zone.definition().type());
        if (dimension > MAX_IDENTIFIER_LENGTH || type > MAX_IDENTIFIER_LENGTH) {
            return none();
        }
        // Two UUIDs, two points, three revisions and two UTF length prefixes.
        return some(7 * Long.BYTES + 6 * Integer.BYTES + 2 * Short.BYTES + dimension + type);
    }

    private static int identifierLength(NamespacedId id) {
        return id.namespace().length() + 1 + id.path().length();
    }

    public static void write(DataOutputStream data, SpatialZone zone) throws IOException {
        writeUuid(data, zone.id());
        writeUuid(data, zone.owner());
        writeId(data, zone.definition().dimension());
        writeId(data, zone.definition().type());
        writePoint(data, zone.definition().bounds().min());
        writePoint(data, zone.definition().bounds().max());
        data.writeLong(zone.revision().value());
        data.writeLong(zone.geometryRevision().value());
        data.writeLong(zone.contentRevision().value());
    }

    public static SpatialZone read(DataInputStream data) throws IOException {
        var id = readUuid(data);
        var owner = readUuid(data);
        var dimension = readId(data);
        var type = readId(data);
        Cuboid bounds;
        try {
            bounds = new Cuboid(readPoint(data), readPoint(data));
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid zone bounds", invalid);
        }
        return new SpatialZone(id, owner, new ZoneDefinition(dimension, type, bounds),
                readRevision(data), readRevision(data), readRevision(data));
    }

    static Revision readRevision(DataInputStream data) throws IOException {
        long value = data.readLong();
        if (value < 0) {
            throw new IOException("Negative archive revision");
        }
        return new Revision(value);
    }

    private static void writeId(DataOutputStream data, NamespacedId id) throws IOException {
        String value = id.toString();
        if (value.length() > MAX_IDENTIFIER_LENGTH) {
            throw new IOException("Zone identifier exceeds archive limit");
        }
        data.writeUTF(value);
    }

    private static NamespacedId readId(DataInputStream data) throws IOException {
        String value = data.readUTF();
        if (value.length() > MAX_IDENTIFIER_LENGTH) {
            throw new IOException("Zone identifier exceeds archive limit");
        }
        var parsed = NamespacedId.parse(value);
        if (parsed.ok() instanceof io.github.f000nkkk.livingrealms.foundation.types.Some<NamespacedId>(var id)) {
            return id;
        }
        throw new IOException("Invalid zone identifier");
    }

    private static void writeUuid(DataOutputStream data, UUID id) throws IOException {
        data.writeLong(id.getMostSignificantBits());
        data.writeLong(id.getLeastSignificantBits());
    }

    private static UUID readUuid(DataInputStream data) throws IOException {
        return new UUID(data.readLong(), data.readLong());
    }

    private static void writePoint(DataOutputStream data, BlockPoint point) throws IOException {
        data.writeInt(point.x());
        data.writeInt(point.y());
        data.writeInt(point.z());
    }

    private static BlockPoint readPoint(DataInputStream data) throws IOException {
        return new BlockPoint(data.readInt(), data.readInt(), data.readInt());
    }
}
