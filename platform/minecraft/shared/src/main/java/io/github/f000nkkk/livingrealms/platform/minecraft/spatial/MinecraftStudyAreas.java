package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenMentorship;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenSchoolPolicy;
import io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry.Settlement;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.LevelResource;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Small owner-thread designation registry, independent of temporary lesson leases. */
final class MinecraftStudyAreas extends SavedData {
    static final int CAPACITY = 32;
    static final int ROSTER_CAPACITY = 8;
    static final CitizenSchoolPolicy PLAYABLE_DEFAULT = new CitizenSchoolPolicy("all", 1000, 9000);
    private static final Identifier ID = Identifier.fromNamespaceAndPath("livingrealms", "study_areas");

    record Entry(UUID settlement, UUID founder, Identifier dimension, BlockPos anchor,
            BlockPos min, BlockPos max, CitizenSchoolPolicy policy, Optional<UUID> teacher, Optional<List<UUID>> roster, boolean autoEnroll, boolean autoStaff) {
        Entry {
            roster = roster.map(List::copyOf);
        }

        boolean allowsLearner(UUID citizen) {
            return roster.isEmpty() || roster.get().contains(citizen);
        }

        boolean allowsTeacher(UUID citizen) {
            return teacher.isEmpty() || teacher.get().equals(citizen);
        }

        Cuboid bounds() {
            return new Cuboid(point(min), point(max));
        }

        boolean matches(Settlement current, BlockPoint marker) {
            return settlement.equals(current.id()) && founder.equals(current.founder())
                    && dimension.toString().equals(current.dimension().toString()) && point(anchor).equals(marker)
                    && current.territory().contains(marker)
                    && CitizenMentorship.studyAreaEligible(bounds(), current.territory());
        }
    }

    private record PolicyFields(String subject, int opens, int closes) {}
    private static final Codec<CitizenSchoolPolicy> POLICY = RecordCodecBuilder.<PolicyFields>create(instance -> instance.group(
            Codec.STRING.fieldOf("subject").forGetter(PolicyFields::subject),
            Codec.intRange(0, CitizenSchoolPolicy.DAY_TICKS - 1).fieldOf("opens").forGetter(PolicyFields::opens),
            Codec.intRange(0, CitizenSchoolPolicy.DAY_TICKS - 1).fieldOf("closes").forGetter(PolicyFields::closes)
    ).apply(instance, PolicyFields::new)).comapFlatMap(fields -> {
        try {
            return DataResult.success(new CitizenSchoolPolicy(fields.subject(), fields.opens(), fields.closes()));
        } catch (IllegalArgumentException invalid) {
            return DataResult.error(() -> "Invalid school policy");
        }
    }, policy -> new PolicyFields(policy.subject(), policy.opens(), policy.closes()));

    private static final Codec<Entry> ENTRY = RecordCodecBuilder.create(instance -> instance.group(
            UUIDUtil.CODEC.fieldOf("settlement").forGetter(Entry::settlement),
            UUIDUtil.CODEC.fieldOf("founder").forGetter(Entry::founder),
            Identifier.CODEC.fieldOf("dimension").forGetter(Entry::dimension),
            BlockPos.CODEC.fieldOf("anchor").forGetter(Entry::anchor),
            BlockPos.CODEC.fieldOf("min").forGetter(Entry::min),
            BlockPos.CODEC.fieldOf("max").forGetter(Entry::max),
            POLICY.optionalFieldOf("policy", CitizenSchoolPolicy.DEFAULT).forGetter(Entry::policy),
            UUIDUtil.CODEC.optionalFieldOf("teacher").forGetter(Entry::teacher),
            UUIDUtil.CODEC.listOf(0, ROSTER_CAPACITY).optionalFieldOf("roster").forGetter(Entry::roster),
            Codec.BOOL.optionalFieldOf("auto_enroll", false).forGetter(Entry::autoEnroll),
            Codec.BOOL.optionalFieldOf("auto_staff", false).forGetter(Entry::autoStaff)
    ).apply(instance, Entry::new));

    static final Codec<MinecraftStudyAreas> CODEC = ENTRY.listOf(0, CAPACITY)
            .fieldOf("areas").codec().comapFlatMap(MinecraftStudyAreas::decode,
                    registry -> new ArrayList<>(registry.entries.values()));
    private static final SavedDataType<MinecraftStudyAreas> TYPE =
            new SavedDataType<>(ID, MinecraftStudyAreas::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private final Map<UUID, Entry> entries = new LinkedHashMap<>();

    private static DataResult<MinecraftStudyAreas> decode(List<Entry> saved) {
        var registry = new MinecraftStudyAreas();
        var teachers = new java.util.HashSet<UUID>();
        var pupils = new java.util.HashSet<UUID>();
        for (var entry : saved) {
            if (entry.autoEnroll() && entry.roster().isEmpty()) return DataResult.error(() -> "Managed enrollment requires a roster");
            if (entry.teacher().isPresent() && !teachers.add(entry.teacher().get())) {
                return DataResult.error(() -> "Duplicate assigned school teacher");
            }
            for (var pupil : entry.roster().orElse(List.of())) {
                if (!pupils.add(pupil)) return DataResult.error(() -> "Duplicate enrolled school pupil");
            }
            try {
                if (!entry.bounds().fitsVolume(CitizenMentorship.MAX_STUDY_CELLS)) {
                    return DataResult.error(() -> "Study area exceeds cell limit");
                }
            } catch (IllegalArgumentException invalid) {
                return DataResult.error(() -> "Invalid study area corners");
            }
            if (registry.entries.putIfAbsent(entry.settlement(), entry) != null) {
                return DataResult.error(() -> "Duplicate study area settlement");
            }
        }
        if (teachers.stream().anyMatch(pupils::contains)) return DataResult.error(() -> "Teacher is also enrolled as pupil");
        return DataResult.success(registry);
    }

    /** Follow native world-data lifecycle, without overwriting an unreadable file. */
    static Option<MinecraftStudyAreas> open(MinecraftServer server) {
        var stored = server.getDataStorage().get(TYPE);
        if (stored != null) return some(stored);
        var path = ID.withSuffix(".dat").resolveAgainst(server.getWorldPath(LevelResource.DATA));
        return Files.notExists(path, LinkOption.NOFOLLOW_LINKS) ? some(new MinecraftStudyAreas()) : none();
    }

    Option<Entry> entry(UUID settlement) {
        var stored = entries.get(settlement);
        return stored == null ? none() : some(stored);
    }

    enum Change { ASSIGNED, SAME, REFUSED }

    Change assign(Settlement settlement, BlockPoint anchor, Cuboid area) {
        return assign(settlement, anchor, area, false);
    }

    /** New player-facing registrations work without further setup; existing settings survive. */
    Change register(Settlement settlement, BlockPoint anchor, Cuboid area) {
        return assign(settlement, anchor, area, true);
    }

    private Change assign(Settlement settlement, BlockPoint anchor, Cuboid area, boolean playableDefaults) {
        if (!settlement.territory().contains(anchor)
                || !CitizenMentorship.studyAreaEligible(area, settlement.territory())) return Change.REFUSED;
        var previous = entries.get(settlement.id());
        boolean current = previous != null && previous.matches(settlement, anchor);
        var policy = current ? previous.policy()
                : playableDefaults ? PLAYABLE_DEFAULT : CitizenSchoolPolicy.DEFAULT;
        var assignment = new Entry(settlement.id(), settlement.founder(),
                Identifier.parse(settlement.dimension().toString()), block(anchor), block(area.min()), block(area.max()), policy,
                current ? previous.teacher() : Optional.empty(),
                current ? previous.roster() : Optional.empty(),
                current && previous.autoEnroll(),
                current ? previous.autoStaff() : playableDefaults);
        if (assignment.equals(previous)) return Change.SAME;
        if (previous == null && entries.size() >= CAPACITY) return Change.REFUSED;
        entries.put(settlement.id(), assignment);
        return Change.ASSIGNED;
    }

    /** Change only the policy of a current owned designation. A real change replaces its identity. */
    Change configure(Settlement settlement, BlockPoint anchor, CitizenSchoolPolicy policy) {
        java.util.Objects.requireNonNull(policy);
        var previous = entries.get(settlement.id());
        if (previous == null || !previous.matches(settlement, anchor)) return Change.REFUSED;
        if (previous.policy().equals(policy)) return Change.SAME;
        entries.put(settlement.id(), new Entry(previous.settlement(), previous.founder(), previous.dimension(),
                previous.anchor(), previous.min(), previous.max(), policy, previous.teacher(), previous.roster(), previous.autoEnroll(), previous.autoStaff()));
        return Change.ASSIGNED;
    }

    /** Assignment is a saved identity, not a live work lease. The host checks residency and qualifications. */
    Change assignTeacher(Settlement settlement, BlockPoint anchor, Optional<UUID> teacher) {
        java.util.Objects.requireNonNull(teacher);
        var previous = entries.get(settlement.id());
        if (previous == null || !previous.matches(settlement, anchor)) return Change.REFUSED;
        if (teacher.isPresent() && entries.values().stream().anyMatch(entry ->
                (!entry.settlement().equals(settlement.id()) && entry.teacher().equals(teacher))
                        || entry.roster().orElse(List.of()).contains(teacher.get()))) return Change.REFUSED;
        return replaceTeacher(previous, teacher, false);
    }

    Change managedStaff(Settlement settlement, BlockPoint anchor) {
        var previous = entries.get(settlement.id());
        if (previous == null || !previous.matches(settlement, anchor)) return Change.REFUSED;
        return replaceTeacher(previous, previous.teacher(), true);
    }

    /** Only an exact current managed designation can accept a new staff member. */
    Change recruitTeacher(Entry expected, UUID citizen) {
        java.util.Objects.requireNonNull(citizen);
        if (entries.get(expected.settlement()) != expected || !expected.autoStaff()) return Change.REFUSED;
        if (entries.values().stream().anyMatch(entry ->
                (!entry.settlement().equals(expected.settlement()) && entry.teacher().filter(citizen::equals).isPresent())
                        || entry.roster().orElse(List.of()).contains(citizen))) return Change.REFUSED;
        return replaceTeacher(expected, Optional.of(citizen), true);
    }

    private Change replaceTeacher(Entry previous, Optional<UUID> teacher, boolean autoStaff) {
        if (previous.teacher().equals(teacher) && previous.autoStaff() == autoStaff) return Change.SAME;
        entries.put(previous.settlement(), new Entry(previous.settlement(), previous.founder(), previous.dimension(),
                previous.anchor(), previous.min(), previous.max(), previous.policy(), teacher, previous.roster(),
                previous.autoEnroll(), autoStaff));
        return Change.ASSIGNED;
    }

    Optional<Entry> dutySchool(UUID citizen, long tick) {
        return entries.values().stream().filter(entry -> entry.teacher().filter(citizen::equals).isPresent()
                && entry.policy().openAt(tick) && (entry.roster().isEmpty() || !entry.roster().get().isEmpty())).findFirst();
    }

    /** Explicit roster mode: absent means open enrollment; an empty list means no pupils. */
    Change changeRoster(Settlement settlement, BlockPoint anchor, UUID pupil, boolean add) {
        java.util.Objects.requireNonNull(pupil);
        var previous = entries.get(settlement.id());
        if (previous == null || !previous.matches(settlement, anchor)) return Change.REFUSED;
        var roster = new ArrayList<>(previous.roster().orElse(List.of()));
        if (add) {
            if (roster.contains(pupil)) return Change.SAME;
            if (roster.size() >= ROSTER_CAPACITY || entries.values().stream().anyMatch(entry ->
                    entry.teacher().filter(pupil::equals).isPresent()
                    || entry.roster().orElse(List.of()).contains(pupil))) return Change.REFUSED;
            roster.add(pupil);
        } else if (!roster.remove(pupil)) {
            return Change.SAME;
        }
        return replaceRoster(previous, Optional.of(roster), previous.autoEnroll());
    }

    Change automaticRoster(Settlement settlement, BlockPoint anchor) {
        var previous = entries.get(settlement.id());
        if (previous == null || !previous.matches(settlement, anchor)) return Change.REFUSED;
        return replaceRoster(previous, Optional.empty(), false);
    }

    Change managedRoster(Settlement settlement, BlockPoint anchor, boolean enabled) {
        var previous = entries.get(settlement.id());
        if (previous == null || !previous.matches(settlement, anchor)) return Change.REFUSED;
        var roster = enabled ? Optional.of(previous.roster().orElse(List.of())) : previous.roster();
        return replaceRoster(previous, roster, enabled);
    }

    /** Bounded snapshot of immutable saved designations. */
    List<Entry> snapshot() {
        return List.copyOf(entries.values());
    }

    /** Only remove residents the host has positively classified as no longer eligible. */
    boolean pruneRoster(Entry expected, java.util.function.Predicate<UUID> remove) {
        if (entries.get(expected.settlement()) != expected || expected.roster().isEmpty()) return false;
        var retained = expected.roster().get().stream().filter(id -> !remove.test(id)).toList();
        return replaceRoster(expected, Optional.of(retained), expected.autoEnroll()) == Change.ASSIGNED;
    }

    private Change replaceRoster(Entry previous, Optional<List<UUID>> roster, boolean autoEnroll) {
        if (previous.roster().equals(roster) && previous.autoEnroll() == autoEnroll) return Change.SAME;
        entries.put(previous.settlement(), new Entry(previous.settlement(), previous.founder(), previous.dimension(),
                previous.anchor(), previous.min(), previous.max(), previous.policy(), previous.teacher(), roster, autoEnroll, previous.autoStaff()));
        return Change.ASSIGNED;
    }

    /** The caller authenticates the current owner. A stale owned designation can be removed. */
    boolean clear(Settlement settlement) {
        var previous = entries.get(settlement.id());
        if (previous == null || !previous.founder().equals(settlement.founder())) return false;
        return entries.remove(settlement.id(), previous);
    }

    void queueSave(MinecraftServer server) {
        server.getDataStorage().set(TYPE, this);
    }

    private static BlockPos block(BlockPoint point) {
        return new BlockPos(point.x(), point.y(), point.z());
    }

    private static BlockPoint point(BlockPos position) {
        return new BlockPoint(position.getX(), position.getY(), position.getZ());
    }
}
