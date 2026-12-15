package io.github.f000nkkk.livingrealms.platform.minecraft.client.entity;

import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenGenetics;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenLifeProfile;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenBodyShape;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenVisualStyle;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenVisualSurface;
import io.github.f000nkkk.livingrealms.foundation.config.ExperimentalFeatures;
import io.github.f000nkkk.livingrealms.platform.minecraft.entity.CitizenAttention;
import io.github.f000nkkk.livingrealms.platform.minecraft.entity.CitizenEntity;
import io.github.f000nkkk.livingrealms.platform.render.CitizenClothedBuild;
import io.github.f000nkkk.livingrealms.platform.render.CitizenHairSilhouette;
import io.github.f000nkkk.livingrealms.platform.render.CitizenBlink;
import io.github.f000nkkk.livingrealms.platform.render.CitizenRestPose;
import io.github.f000nkkk.livingrealms.platform.render.CitizenBedPose;
import com.mojang.math.Axis;
import io.github.f000nkkk.livingrealms.platform.render.CitizenEyeLight;
import io.github.f000nkkk.livingrealms.platform.render.CitizenElbowMotion;
import io.github.f000nkkk.livingrealms.platform.render.CitizenGait;
import io.github.f000nkkk.livingrealms.platform.render.CitizenIdleGaze;
import io.github.f000nkkk.livingrealms.platform.render.CitizenKneeMotion;
import io.github.f000nkkk.livingrealms.platform.render.CitizenRenderDetail;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Shared renderer. Experimental layers use a fixed resource catalog, never per-citizen textures. */
public final class CitizenRenderer extends HumanoidMobRenderer<CitizenEntity, CitizenRenderer.State,
        HumanoidModel<CitizenRenderer.State>> {
    private static final String SKIN_DIRECTORY = "textures/entity/citizen/";
    private static final List<Identifier> SKINS = List.of(skin("green"), skin("blue"), skin("ochre"));
    private static final float SHADOW_RADIUS = 0.4F;
    // Face decals stay close to the skin; the hair and clothing have outer shells.
    private static final float[] INFLATION = {0, 0.008F, 0.016F, 0.024F, 0.032F, 0.040F,
            0.16F, 0.07F, 0.08F, CitizenBodyShape.BOOT_LAYER_GROW_PIXELS, 0.23F, 0.28F, 0.048F, 0.11F};
    private static final int[] SKIN_TINT = {0xffe6b58c, 0xffb17a55, 0xff6b4835};
    private static final int[] LIP_TINT = {0xffb77d70, 0xff90584b, 0xff633b32};
    private static final int[] HAIR_TINT = {0xff493328, 0xff925c37, 0xffc7a263};
    private static final int GREY_HAIR = 0xffaaa69c;
    private static final int WHITE = 0xffffffff;
    private static final CitizenVisualStyle.Layer[] LAYERS = CitizenVisualStyle.Layer.values();
    private static final Identifier[][] TEXTURES = catalog();
    private static final Identifier VOXEL_HAIR = skin("layers/hair/voxels");
    private static final List<Identifier> LEFT_EYES = List.of(
            skin("layers/eyes/left-0"), skin("layers/eyes/left-1"), skin("layers/eyes/left-2"));
    private static final List<Identifier> RIGHT_EYES = List.of(
            skin("layers/eyes/right-0"), skin("layers/eyes/right-1"), skin("layers/eyes/right-2"));
    private static final List<Identifier> DIM_EYES = dimEyes("");
    private static final List<Identifier> DIM_LEFT_EYES = dimEyes("left-");
    private static final List<Identifier> DIM_RIGHT_EYES = dimEyes("right-");
    private static final double PUPIL_DISTANCE_SQ = 10 * 10;
    private static final Identifier HALF_EYES = skin("layers/eyes/half");
    private static final Identifier CLOSED_EYES = skin("layers/eyes/closed");
    // The test-only step rehearsal has different acceptance criteria from the normal appearance.
    private static final boolean STEP_REHEARSAL = ExperimentalFeatures.enabled();

    /* Initialize only while rendering a live world, after item components are bound. */
    private ItemStack buildProp;
    private ItemStack shovelProp;
    private ItemStack craftingTableProp;
    private ItemStack oakPlanksProp;
    private ItemStack woodenPickaxeProp;
    private ItemStack stonePickaxeProp;
    private final ItemModelResolver workItems;
    private final CitizenEyeLight pupilLight = new CitizenEyeLight();
    private final Map<CitizenEntity, GaitState> gait = new WeakHashMap<>();
    private WeakReference<Level> gaitWorld = new WeakReference<>(null);
    private WeakReference<Level> pupilWorld = new WeakReference<>(null);

    private static final class GaitState {
        private final CitizenGait stride;
        private final LongHairMotion hairMotion = new LongHairMotion();
        private final CitizenGarmentMotion garmentMotion = new CitizenGarmentMotion();
        private int floorTick = Integer.MIN_VALUE;
        private boolean supported;

        GaitState(int identityHash) {
            stride = new CitizenGait(identityHash);
        }

        boolean grounded(CitizenEntity entity) {
            if (entity.onGround()) return true;
            if (!CitizenGait.canSampleFlatProjectionSupport(entity.isNoAi(), entity.isNoGravity(), entity.getY())) {
                return false;
            }
            if (floorTick != entity.tickCount) {
                floorTick = entity.tickCount;
                // Authoritative flat routes advance a no-gravity projection without vanilla MoveControl.
                var floor = BlockPos.containing(entity.getX(), Math.rint(entity.getY()) - 1, entity.getZ());
                var level = entity.level();
                supported = level.hasChunkAt(floor)
                        && level.getBlockState(floor).isCollisionShapeFullBlock(level, floor);
            }
            return supported;
        }
    }

    public static final class State extends HumanoidRenderState {
        private int skinIndex;
        private int visualKey = CitizenVisualStyle.NO_STYLE;
        private CitizenBodyShape shape = CitizenBodyShape.NEUTRAL;
        private CitizenRenderDetail detail = CitizenRenderDetail.FULL;
        private CitizenBlink blink = CitizenBlink.OPEN;
        private CitizenIdleGaze.Eyes eyes = CitizenIdleGaze.Eyes.CENTER;
        private boolean dilated;
        private CitizenClothedBuild clothedBuild = CitizenClothedBuild.ORIGINAL;
        private CitizenHairSilhouette hair = CitizenHairSilhouette.CROP;
        private int hairTint = HAIR_TINT[0];
        private LongHairMotion.Pose hairMotion = LongHairMotion.Pose.REST;
        private float garmentDepth;
        private CitizenRehearsalModelPose rehearsal;
        private boolean stepLeadsLeft;
        private float leftKnee;
        private float rightKnee;
        private float leftElbow;
        private float rightElbow;
        private Vec3 recoilOffset = Vec3.ZERO;
        private CitizenRestPose rest = CitizenRestPose.AWAKE;
        private CitizenBedPose bedRest;
        private float greetingArm;
        private float mealArm;
        private float feedingArm;
        private float carryingArm;
    }

    public CitizenRenderer(EntityRendererProvider.Context context) {
        super(context, new CitizenModel(JointedCitizenLimbs.bake(0, true, true, false, true)), SHADOW_RADIUS);
        workItems = context.getItemModelResolver();
        for (var layer : LAYERS) {
            if (layer != CitizenVisualStyle.Layer.SKIN) {
                addLayer(new TextureLayer(this, layer));
            }
        }
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    public void extractRenderState(CitizenEntity entity, State state, float partialTicks) {
        super.extractRenderState(entity, state, partialTicks);
        var workProp = entity.workProp();
        var prop = switch (workProp) {
            case NONE, BARE_HAND -> ItemStack.EMPTY;
            case STOCK_ITEM, EATING, MEAL_CARRY, FEEDING -> entity.workItem();
            case BUILD_BLOCK -> {
                if (buildProp == null) buildProp = new ItemStack(Items.COBBLESTONE);
                yield buildProp;
            }
            case STONE_PICKAXE -> {
                if (stonePickaxeProp == null) stonePickaxeProp = new ItemStack(Items.STONE_PICKAXE);
                yield stonePickaxeProp;
            }
            case WOODEN_PICKAXE -> {
                if (woodenPickaxeProp == null) woodenPickaxeProp = new ItemStack(Items.WOODEN_PICKAXE);
                yield woodenPickaxeProp;
            }
            case OAK_PLANKS -> {
                if (oakPlanksProp == null) oakPlanksProp = new ItemStack(Items.OAK_PLANKS);
                yield oakPlanksProp;
            }
            case CRAFTING_TABLE -> {
                if (craftingTableProp == null) craftingTableProp = new ItemStack(Items.CRAFTING_TABLE);
                yield craftingTableProp;
            }
            case SHOVEL -> {
                if (shovelProp == null) shovelProp = new ItemStack(Items.WOODEN_SHOVEL);
                yield shovelProp;
            }
        };
        if (!prop.isEmpty()) {
            if (state.mainArm == HumanoidArm.RIGHT) {
                state.rightArmPose = HumanoidModel.ArmPose.ITEM;
                state.rightHandItemStack = prop;
                workItems.updateForLiving(state.rightHandItemState, prop,
                        ItemDisplayContext.THIRD_PERSON_RIGHT_HAND, entity);
            } else {
                state.leftArmPose = HumanoidModel.ArmPose.ITEM;
                state.leftHandItemStack = prop;
                workItems.updateForLiving(state.leftHandItemState, prop,
                        ItemDisplayContext.THIRD_PERSON_LEFT_HAND, entity);
            }
        }
        state.visualKey = CitizenVisualStyle.NO_STYLE;
        state.shape = CitizenBodyShape.NEUTRAL;
        state.detail = CitizenRenderDetail.FULL;
        state.blink = CitizenBlink.OPEN;
        state.eyes = CitizenIdleGaze.Eyes.CENTER;
        state.dilated = false;
        state.clothedBuild = CitizenClothedBuild.ORIGINAL;
        state.hairMotion = LongHairMotion.Pose.REST;
        state.garmentDepth = 0;
        state.rehearsal = null;
        state.leftKnee = state.rightKnee = 0;
        state.leftElbow = state.rightElbow = 0;
        int identityHash = entity.getUUID().hashCode();
        state.skinIndex = Math.floorMod(identityHash, SKINS.size());
        state.hair = CitizenHairSilhouette.unsynchronized(identityHash);
        state.hairTint = HAIR_TINT[state.skinIndex];
        if (entity.hasAppearance()) {
            var genome = entity.visualGenome();
            state.skinIndex = genome.phenotype(CitizenGenetics.Locus.HAIR) % SKINS.size();
            state.hair = CitizenHairSilhouette.select(entity.visualSex(), entity.visualStage(),
                    CitizenVisualStyle.hairStyle(entity.visualStyleKey()), identityHash);
            state.hairTint = entity.visualStage() == CitizenLifeProfile.Stage.ELDER ? GREY_HAIR : HAIR_TINT[state.skinIndex];
            state.shape = CitizenBodyShape.forLife(entity.visualSex(), entity.visualStage());
            state.visualKey = entity.visualStyleKey();
            state.clothedBuild = CitizenClothedBuild.select(entity.visualSex(), entity.visualStage(), identityHash);
            state.detail = CitizenRenderDetail.forDistanceSquared(state.distanceToCameraSq);
            state.blink = CitizenBlink.at(entity.tickCount, identityHash, state.distanceToCameraSq);
            if (state.distanceToCameraSq <= PUPIL_DISTANCE_SQ) {
                var level = entity.level();
                if (pupilWorld.get() != level) {
                    pupilLight.clear();
                    pupilWorld = new WeakReference<>(level);
                }
                state.dilated = pupilLight.dilated(entity.getUUID(), entity.tickCount, () ->
                        level.getMaxLocalRawBrightness(BlockPos.containing(entity.getX(), entity.getEyeY(), entity.getZ())));
            }
        }
        var attention = state.deathTime == 0 ? entity.visualAttention(partialTicks) : null;
        applyWalking(entity, state, partialTicks, identityHash, attention);
        state.rest = entity.visualRest(partialTicks, state.deathTime == 0 && state.hasPose(Pose.STANDING)
                && !state.isPassenger && !state.isInWater && !state.isUsingItem && !entity.isSwinging()
                && state.walkAnimationSpeed < .08F && attention == null);
        if (state.rest.weight() > 0) {
            float weight = state.rest.weight();
            state.yRot *= 1F - weight;
            state.xRot = state.xRot * (1F - weight) + state.rest.headPitch();
            state.eyes = CitizenIdleGaze.Eyes.CENTER;
            if (weight >= .75F) state.blink = CitizenBlink.CLOSED;
            else if (weight >= .25F) state.blink = CitizenBlink.HALF;
        }
        // Reset on every reused render state. No walking, attention or work pose
        // may coexist with a bed projection.
        state.bedRest = state.deathTime == 0 && state.hasPose(Pose.STANDING) && !state.isPassenger
                && !state.isInWater && !state.isUsingItem && !entity.isSwinging()
                && workProp == CitizenEntity.WorkProp.NONE && state.walkAnimationSpeed < .08F
                && attention == null ? entity.visualBedRest() : null;
        if (state.bedRest != null) {
            state.walkAnimationSpeed = 0F;
            state.yRot = 0F;
            state.xRot = 0F;
            state.leftKnee = state.rightKnee = state.leftElbow = state.rightElbow = 0F;
            state.blink = CitizenBlink.CLOSED;
            state.eyes = CitizenIdleGaze.Eyes.CENTER;
            state.hairMotion = LongHairMotion.Pose.REST;
            state.recoilOffset = Vec3.ZERO;
        }
        state.mealArm = 0F;
        if (workProp == CitizenEntity.WorkProp.EATING && !prop.isEmpty()
                && state.deathTime == 0 && state.hasPose(Pose.STANDING)
                && !state.isPassenger && !state.isInWater && attention == null
                && state.walkAnimationSpeed < .08F) {
            state.mealArm = .85F + .15F * (float) Math.sin((entity.tickCount + partialTicks) * .65);
            state.xRot += 8F * state.mealArm;
            if (state.mainArm == HumanoidArm.RIGHT) state.rightElbow = -1.05F * state.mealArm;
            else state.leftElbow = -1.05F * state.mealArm;
        }
        state.feedingArm = 0F;
        state.carryingArm = 0F;
        if (!prop.isEmpty() && state.deathTime == 0 && state.hasPose(Pose.STANDING)
                && !state.isPassenger && !state.isInWater && attention == null) {
            if (workProp == CitizenEntity.WorkProp.MEAL_CARRY) {
                state.carryingArm = 1F;
                if (state.mainArm == HumanoidArm.RIGHT) state.rightElbow = -.85F;
                else state.leftElbow = -.85F;
            } else if (workProp == CitizenEntity.WorkProp.FEEDING && state.walkAnimationSpeed < .08F) {
                state.feedingArm = .85F + .15F * (float) Math.sin((entity.tickCount + partialTicks) * .35);
                state.xRot += 12F * state.feedingArm;
                if (state.mainArm == HumanoidArm.RIGHT) state.rightElbow = -.35F * state.feedingArm;
                else state.leftElbow = -.35F * state.feedingArm;
            }
        }
        state.greetingArm = 0F;
        if (attention != null && !attention.hit() && state.hasPose(Pose.STANDING)
                && !state.isPassenger && !state.isInWater && !state.isUsingItem && !entity.isSwinging()
                && workProp == CitizenEntity.WorkProp.NONE && state.walkAnimationSpeed < .08F) {
            state.greetingArm = attention.greetingArm();
            state.xRot += 10F * attention.greetingNod();
            if (state.greetingArm > 0) {
                if (state.mainArm == HumanoidArm.RIGHT) state.rightElbow = -.55F * state.greetingArm;
                else state.leftElbow = -.55F * state.greetingArm;
            }
        }
        state.recoilOffset = Vec3.ZERO;
        if (attention != null && attention.recoil() > 0 && !state.isPassenger) {
            double yaw = Math.toRadians(attention.yaw());
            double weight = Math.clamp(entity.getScale(), .65, 1.15) * attention.recoil();
            var offset = new Vec3(.22 * Math.sin(yaw) * weight, .09 * weight, -.22 * Math.cos(yaw) * weight);
            if (entity.level().noCollision(entity, entity.getBoundingBox().expandTowards(offset))) {
                state.recoilOffset = offset;
            }
        }
        if (STEP_REHEARSAL && state.hasPose(Pose.STANDING) && !state.isPassenger && !state.isInWater) {
            applyStepPose(entity, state, partialTicks, identityHash);
        }
    }

    @Override
    public Vec3 getRenderOffset(State state) {
        var offset = super.getRenderOffset(state).add(state.recoilOffset);
        if (state.bedRest == null) return offset;
        var bed = state.bedRest;
        return offset.add(bed.centerX(), bed.surfaceY(), bed.centerZ());
    }

    @Override
    protected void setupRotations(State state, PoseStack pose, float bodyRot, float entityScale) {
        if (state.bedRest == null) {
            super.setupRotations(state, pose, bodyRot, entityScale);
            return;
        }
        // Model origin is at the feet. Center the body on the two-block bed;
        // rotate the complete model and all clothing layers face-up.
        var bed = state.bedRest;
        pose.translate(-bed.directionX() * .9F * entityScale, .13F * entityScale,
                -bed.directionZ() * .9F * entityScale);
        pose.mulPose(Axis.YP.rotationDegrees(bed.yaw()));
        pose.mulPose(Axis.XP.rotationDegrees(90F));
    }

    private static void applyStepPose(CitizenEntity entity, State state, float partialTicks, int identityHash) {
        var terrain = entity.visualTerrainStep();
        float yaw;
        if (terrain != null) {
            double x = state.x - terrain.originX();
            double z = state.z - terrain.originZ();
            double forward = switch (terrain.direction()) {
                case 0 -> z;
                case 1 -> -x;
                case 2 -> -z;
                default -> x;
            };
            double lateral = (terrain.direction() & 1) == 0 ? x : z;
            if (Math.abs(lateral) > .125) return;
            state.rehearsal = CitizenRehearsalModelPose.terrain(terrain.rise(), terrain.age() - 1 + partialTicks,
                    entity.getScale(), state.shape.legLength(), forward, state.y - terrain.originY());
            state.stepLeadsLeft = CitizenRehearsalModelPose.terrainLeadsLeft(
                    terrain.originX(), terrain.originZ(), identityHash);
            yaw = terrain.direction() * 90F;
        } else {
            var rehearsal = entity.visualStepRehearsal();
            if (rehearsal == null) return;
            state.rehearsal = CitizenRehearsalModelPose.sample(rehearsal.rise(),
                    rehearsal.age() + partialTicks, entity.getScale(), state.shape.legLength());
            state.stepLeadsLeft = true;
            yaw = rehearsal.yaw();
        }
        if (state.rehearsal != null) {
            state.bodyRot = yaw;
            state.yRot = 0;
            state.walkAnimationSpeed = 0;
        }
    }

    private void applyWalking(CitizenEntity entity, State state, float partialTicks, int identityHash, CitizenAttention attention) {
        Level world = entity.level();
        if (gaitWorld.get() != world) {
            gait.clear();
            gaitWorld = new WeakReference<>(world);
        }
        boolean standing = state.hasPose(Pose.STANDING) && !state.isPassenger && !state.isInWater;
        boolean walkPose = standing && !state.isVisuallySwimming && !state.isFallFlying && !state.isUsingItem;
        var clock = gait.computeIfAbsent(entity, ignored -> new GaitState(identityHash));
        boolean grounded = walkPose && clock.grounded(entity);
        var stride = clock.stride.sample(
                entity.tickCount, entity.getX(), entity.getZ(), grounded, state.shape.legLength(), partialTicks);
        if (walkPose) {
            // Hips/shoulders are posed by HumanoidModel; every clothing layer and
            // both secondary joint bends must use that same distance clock.
            state.walkAnimationPos = stride.position();
            state.walkAnimationSpeed = stride.strength();
        }
        if (state.clothedBuild != CitizenClothedBuild.ORIGINAL && standing) {
            state.garmentDepth = clock.garmentMotion.sample(entity.tickCount,
                    entity.getX(), entity.getY(), entity.getZ(), partialTicks);
        }
        boolean canLook = standing && !state.isUsingItem;
        boolean idleLook = canLook && state.visualKey != CitizenVisualStyle.NO_STYLE;
        boolean focused = canLook && attention != null && (attention.hit() || state.walkAnimationSpeed < .08F);
        float idleYaw = idleLook ? CitizenIdleGaze.yaw(entity.tickCount, partialTicks, identityHash,
                state.walkAnimationSpeed, state.yRot, state.distanceToCameraSq) : 0F;
        float idlePitch = idleLook ? CitizenIdleGaze.pitch(idleYaw, state.xRot, identityHash) : 0F;
        state.yRot += idleYaw;
        state.xRot += idlePitch;
        if (focused) {
            state.yRot += (attention.relativeYaw(state.bodyRot) - state.yRot) * attention.look();
            state.xRot += (attention.relativePitch() - state.xRot) * attention.look();
        }
        state.eyes = CitizenIdleGaze.eyes(focused ? state.yRot : idleYaw);
        if (state.hair == CitizenHairSilhouette.LONG && standing
                && state.distanceToCameraSq < LongHairMotion.SAMPLE_LIMIT_SQ) {
            float heading = entity.getYHeadRot();
            float body = entity.getPreciseBodyRotation(1F);
            if (idleLook) {
                float tickStrength = walkPose
                        ? clock.stride.sample(entity.tickCount, entity.getX(), entity.getZ(),
                                grounded, state.shape.legLength(), 1).strength()
                        : state.walkAnimationSpeed;
                heading = LongHairMotion.headingWithIdleGaze(entity.tickCount, identityHash, heading,
                        body, tickStrength, state.distanceToCameraSq);
            }
            if (focused) {
                var tickCue = entity.visualAttention(1F);
                if (tickCue != null) {
                    float relative = (float) Math.IEEEremainder((double) heading - body, 360);
                    heading += (tickCue.relativeYaw(body) - relative) * tickCue.look();
                }
            }
            state.hairMotion = clock.hairMotion.sample(entity.tickCount,
                    entity.getX(), entity.getY(), entity.getZ(), heading, partialTicks)
                    .atDistanceSq(state.distanceToCameraSq);
        }
        if (!idleLook) return;
        if (grounded) {
            state.leftKnee = CitizenKneeMotion.angle(state.walkAnimationPos, state.walkAnimationSpeed, true);
            state.rightKnee = CitizenKneeMotion.angle(state.walkAnimationPos, state.walkAnimationSpeed, false);
            if (!entity.isSwinging()) {
                state.leftElbow = CitizenElbowMotion.angle(state.walkAnimationPos, state.walkAnimationSpeed, true);
                state.rightElbow = CitizenElbowMotion.angle(state.walkAnimationPos, state.walkAnimationSpeed, false);
            }
        }
    }

    @Override
    public Identifier getTextureLocation(State state) {
        return state.visualKey == CitizenVisualStyle.NO_STYLE
                ? SKINS.get(state.skinIndex) : texture(state, CitizenVisualStyle.Layer.SKIN);
    }

    private static Identifier texture(State state, CitizenVisualStyle.Layer layer) {
        if (layer == CitizenVisualStyle.Layer.HAIR) return VOXEL_HAIR;
        if (layer == CitizenVisualStyle.Layer.EYES && state.blink != CitizenBlink.OPEN) {
            return state.blink == CitizenBlink.HALF ? HALF_EYES : CLOSED_EYES;
        }
        int variant = CitizenVisualStyle.variant(state.visualKey, layer);
        if (layer == CitizenVisualStyle.Layer.EYES) {
            if (state.dilated) {
                return switch (state.eyes) {
                    case LEFT -> DIM_LEFT_EYES.get(variant);
                    case RIGHT -> DIM_RIGHT_EYES.get(variant);
                    case CENTER -> DIM_EYES.get(variant);
                };
            }
            return switch (state.eyes) {
                case LEFT -> LEFT_EYES.get(variant);
                case RIGHT -> RIGHT_EYES.get(variant);
                case CENTER -> TEXTURES[layer.ordinal()][variant];
            };
        }
        return TEXTURES[layer.ordinal()][variant];
    }

    private static List<Identifier> dimEyes(String direction) {
        String prefix = "layers/eyes/dim-" + direction;
        return List.of(skin(prefix + "0"), skin(prefix + "1"), skin(prefix + "2"));
    }

    private static int tint(State state, CitizenVisualStyle.Layer layer) {
        if (layer == CitizenVisualStyle.Layer.HAIR) return state.hairTint;
        int skin = CitizenVisualStyle.variant(state.visualKey, CitizenVisualStyle.Layer.SKIN);
        int hair = CitizenVisualStyle.variant(state.visualKey, CitizenVisualStyle.Layer.HAIR);
        return switch (layer) {
            case FACE, NOSE, AGE_MARKS -> SKIN_TINT[skin];
            case EYES -> state.blink == CitizenBlink.OPEN ? WHITE : SKIN_TINT[skin];
            case LIPS -> LIP_TINT[skin];
            case EYEBROWS, BEARD -> CitizenVisualStyle.variant(state.visualKey, CitizenVisualStyle.Layer.AGE_MARKS) != 0
                    ? GREY_HAIR : HAIR_TINT[hair];
            default -> WHITE;
        };
    }

    private static Identifier[][] catalog() {
        var result = new Identifier[LAYERS.length][CitizenVisualStyle.VARIANTS];
        for (var layer : LAYERS) {
            if (layer == CitizenVisualStyle.Layer.HAIR) continue;
            for (int variant = 0; variant < CitizenVisualStyle.VARIANTS; variant++) {
                result[layer.ordinal()][variant] = skin("layers/" + layer.name().toLowerCase(Locale.ROOT) + "/" + variant);
            }
        }
        return result;
    }

    private static Identifier skin(String name) {
        return Identifier.fromNamespaceAndPath(LivingRealmsCore.MOD_ID, SKIN_DIRECTORY + name + ".png");
    }

    /** Both the base and every reusable overlay evaluate the same proportions after
     * vanilla animation; no per-entity model, skeleton or collision change. */
    private static final class CitizenModel extends HumanoidModel<State> {
        private static final CitizenClothedBuild[] BUILDS = CitizenClothedBuild.values();
        private final CitizenVisualStyle.Layer surfaceLayer;
        private final ModelPart[] torsoVariants;
        private final Joint leftKnee;
        private final Joint rightKnee;
        private final Joint leftElbow;
        private final Joint rightElbow;

        private record Joint(ModelPart lower, ModelPart inset) {
            static Joint of(ModelPart part) {
                return part.hasChild(JointedCitizenLimbs.LOWER)
                        ? new Joint(part.getChild(JointedCitizenLimbs.LOWER), part.getChild(JointedCitizenLimbs.INSET)) : null;
            }

            static void apply(Joint joint, float angle) {
                if (joint == null) return;
                joint.lower.xRot = angle;
                joint.inset.visible = angle != 0;
            }
        }

        private CitizenModel(ModelPart root) {
            this(root, CitizenVisualStyle.Layer.SKIN);
        }

        private CitizenModel(ModelPart root, CitizenVisualStyle.Layer surfaceLayer) {
            super(root);
            this.surfaceLayer = surfaceLayer;
            if (body.hasChild(ClothedCitizenTorso.ORIGINAL)) {
                torsoVariants = new ModelPart[BUILDS.length];
                for (var build : BUILDS) {
                    torsoVariants[build.ordinal()] = body.getChild(
                            build == CitizenClothedBuild.ORIGINAL ? ClothedCitizenTorso.ORIGINAL : build.name());
                }
            } else torsoVariants = null;
            leftKnee = Joint.of(leftLeg);
            rightKnee = Joint.of(rightLeg);
            leftElbow = Joint.of(leftArm);
            rightElbow = Joint.of(rightArm);
        }

        @Override
        public void setupAnim(State state) {
            super.setupAnim(state);
            var shape = state.shape;
            float upper = shape.upperBodyOffset();
            float lower = shape.legOffset();
            head.xScale = head.yScale = head.zScale = shape.headScale();
            head.y += upper;
            boolean slim = state.clothedBuild != CitizenClothedBuild.ORIGINAL;
            if (torsoVariants != null) {
                for (var build : BUILDS) {
                    var contour = torsoVariants[build.ordinal()];
                    contour.visible = build == state.clothedBuild;
                    if (build != CitizenClothedBuild.ORIGINAL) {
                        ClothedCitizenTorso.applyDepth(contour, contour.visible ? state.garmentDepth : 0);
                    }
                }
            }
            body.xScale = slim ? CitizenClothedBuild.TORSO_WIDTH : shape.shoulderWidth();
            body.yScale = shape.torsoLength();
            body.y += upper;
            proportionArm(rightArm, shape, upper, slim);
            proportionArm(leftArm, shape, upper, slim);
            proportionLeg(rightLeg, shape, lower);
            proportionLeg(leftLeg, shape, lower);
            Joint.apply(leftKnee, state.leftKnee);
            Joint.apply(rightKnee, state.rightKnee);
            Joint.apply(leftElbow, state.leftElbow);
            Joint.apply(rightElbow, state.rightElbow);
            if (state.mealArm > 0 && state.rehearsal == null) {
                var arm = state.mainArm == HumanoidArm.RIGHT ? rightArm : leftArm;
                arm.xRot = -.85F * state.mealArm;
                arm.yRot = (state.mainArm == HumanoidArm.RIGHT ? -.25F : .25F) * state.mealArm;
            }
            if (state.rehearsal == null && (state.carryingArm > 0 || state.feedingArm > 0)) {
                var arm = state.mainArm == HumanoidArm.RIGHT ? rightArm : leftArm;
                arm.xRot = state.carryingArm > 0 ? -.38F : -.95F * state.feedingArm;
                arm.yRot = (state.mainArm == HumanoidArm.RIGHT ? -.12F : .12F);
            }
            if (state.greetingArm > 0 && state.rehearsal == null) {
                var arm = state.mainArm == HumanoidArm.RIGHT ? rightArm : leftArm;
                arm.xRot -= .45F * state.greetingArm;
                arm.zRot += (state.mainArm == HumanoidArm.RIGHT ? .12F : -.12F) * state.greetingArm;
            }
            if (state.bedRest != null) {
                head.xRot = head.yRot = head.zRot = 0F;
                body.xRot = body.yRot = body.zRot = 0F;
                rightArm.xRot = leftArm.xRot = rightLeg.xRot = leftLeg.xRot = 0F;
                rightArm.yRot = leftArm.yRot = rightLeg.yRot = leftLeg.yRot = 0F;
                rightArm.zRot = leftArm.zRot = rightLeg.zRot = leftLeg.zRot = 0F;
            }
            if (state.rest.weight() > 0 && state.rehearsal == null) {
                rightArm.zRot += state.rest.armBreath();
                leftArm.zRot -= state.rest.armBreath();
            }
            if (state.rehearsal != null) {
                var pose = state.rehearsal;
                positionForRehearsal(head, pose);
                positionForRehearsal(body, pose);
                positionForRehearsal(leftArm, pose);
                positionForRehearsal(rightArm, pose);
                positionForRehearsal(leftLeg, pose);
                positionForRehearsal(rightLeg, pose);
                if (state.stepLeadsLeft) {
                    bendForRehearsal(leftLeg, leftKnee, pose.leadHip(), pose.leadKnee());
                    bendForRehearsal(rightLeg, rightKnee, pose.trailHip(), pose.trailKnee());
                } else {
                    bendForRehearsal(rightLeg, rightKnee, pose.leadHip(), pose.leadKnee());
                    bendForRehearsal(leftLeg, leftKnee, pose.trailHip(), pose.trailKnee());
                }
            }
            // Reapply after vanilla animation so a reused model never inherits another layer's visibility.
            head.visible = CitizenVisualSurface.visible(surfaceLayer, CitizenVisualSurface.HEAD);
            if (surfaceLayer == CitizenVisualStyle.Layer.HAIR) {
                head.skipDraw = true; // No bitmap hair on the vanilla head or hat.
                hat.visible = false;
                VoxelCitizenHair.pose(head, state.hair, state.hairMotion);
            }
            body.visible = CitizenVisualSurface.visible(surfaceLayer, CitizenVisualSurface.TORSO);
            rightArm.visible = leftArm.visible = CitizenVisualSurface.visible(surfaceLayer, CitizenVisualSurface.ARMS);
            rightLeg.visible = leftLeg.visible = CitizenVisualSurface.visible(surfaceLayer, CitizenVisualSurface.LEGS);
        }

        private static void positionForRehearsal(ModelPart part, CitizenRehearsalModelPose pose) {
            part.y += pose.down();
            part.z += pose.back();
        }

        private static void bendForRehearsal(ModelPart leg, Joint knee, float hipAngle, float kneeAngle) {
            leg.zScale = leg.yScale;
            leg.xRot = hipAngle;
            leg.yRot = leg.zRot = 0;
            Joint.apply(knee, kneeAngle);
        }

        private static void proportionArm(ModelPart arm, CitizenBodyShape shape, float upper, boolean slim) {
            arm.x *= slim ? CitizenClothedBuild.ARM_PIVOT : shape.shoulderWidth();
            arm.y += upper;
            arm.xScale = slim ? CitizenClothedBuild.ARM_WIDTH : shape.limbWidth();
            arm.zScale = shape.limbWidth();
            arm.yScale = shape.armLength();
        }

        private static void proportionLeg(ModelPart leg, CitizenBodyShape shape, float lower) {
            leg.x *= shape.shoulderWidth();
            leg.y += lower;
            leg.xScale = leg.zScale = shape.limbWidth();
            leg.yScale = shape.legLength();
        }
    }

    private static final class TextureLayer extends RenderLayer<State, HumanoidModel<State>> {
        private final CitizenVisualStyle.Layer layer;
        private final HumanoidModel<State> model;

        private TextureLayer(CitizenRenderer parent, CitizenVisualStyle.Layer layer) {
            super(parent);
            this.layer = layer;
            model = new CitizenModel(JointedCitizenLimbs.bake(INFLATION[layer.ordinal()],
                    CitizenVisualSurface.visible(layer, CitizenVisualSurface.ARMS),
                    CitizenVisualSurface.visible(layer, CitizenVisualSurface.LEGS),
                    layer == CitizenVisualStyle.Layer.HAIR,
                    CitizenVisualSurface.visible(layer, CitizenVisualSurface.TORSO)), layer);
        }

        @Override
        public void submit(PoseStack pose, SubmitNodeCollector collector, int light, State state,
                float yRot, float xRot) {
            if (state.isInvisible || !state.detail.draws(layer)
                    || state.visualKey == CitizenVisualStyle.NO_STYLE && layer != CitizenVisualStyle.Layer.HAIR) return;
            if (switch (layer) {
                case COAT, APRON, AGE_MARKS, BEARD -> CitizenVisualStyle.variant(state.visualKey, layer) == 0;
                default -> false;
            }) return;
            coloredCutoutModelCopyLayerRender(model, texture(state, layer), pose, collector, light,
                    state, tint(state, layer), layer.ordinal());
        }
    }
}
