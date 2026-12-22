package dev.silverwall.orbiscraft.survival;

import java.util.Map;
import java.util.WeakHashMap;

import com.mojang.serialization.Codec;
import dev.silverwall.orbiscraft.OrbisCraft;
import dev.silverwall.orbiscraft.block.RoomScanTracker;
import dev.silverwall.orbiscraft.registry.ModBiomeTags;
import dev.silverwall.orbiscraft.registry.ModDimensions;
import dev.silverwall.orbiscraft.registry.ModItems;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;

public final class PlayerAirSystem {
    public static final int MAX_OXYGEN = 4_800;
    public static final int OXYGEN_REFILL_PER_TICK = 48;
    public static final int PHASE_ONE_TICKS = 200;
    public static final int PHASE_TWO_TICKS = 60;
    public static final int PHASE_TWO_START_TICK = PHASE_ONE_TICKS + 1;
    public static final int DEATH_TICK = PHASE_ONE_TICKS + PHASE_TWO_TICKS + 1;
    public static final int RECOVERY_DURATION_TICKS = 20;
    public static final int PRESSURE_WARNING_DURATION_TICKS = 100;
    private static final Map<ServerPlayer, Integer> PRESSURE_WARNING_TIMERS = new WeakHashMap<>();
    private static final Identifier SLOWDOWN_ID =
            Identifier.fromNamespaceAndPath(OrbisCraft.MOD_ID, "asphyxiation_slowdown");

    public static final AttachmentType<Integer> SUIT_OXYGEN = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(OrbisCraft.MOD_ID, "suit_oxygen"),
            b -> b.initializer(() -> MAX_OXYGEN).persistent(Codec.INT)
                    .syncWith(ByteBufCodecs.VAR_INT, AttachmentSyncPredicate.targetOnly()));
    public static final AttachmentType<Integer> ASPHYXIATION_TICKS = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(OrbisCraft.MOD_ID, "asphyxiation_ticks"),
            b -> b.initializer(() -> 0).persistent(Codec.INT)
                    .syncWith(ByteBufCodecs.VAR_INT, AttachmentSyncPredicate.targetOnly()));
    public static final AttachmentType<Boolean> ASPHYXIATION_AUDIBLE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(OrbisCraft.MOD_ID, "asphyxiation_audible"),
            b -> b.initializer(() -> false).persistent(Codec.BOOL)
                    .syncWith(ByteBufCodecs.BOOL, AttachmentSyncPredicate.targetOnly()));
    public static final AttachmentType<Integer> RECOVERY_TICKS = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(OrbisCraft.MOD_ID, "recovery_ticks"),
            b -> b.initializer(() -> 0).persistent(Codec.INT)
                    .syncWith(ByteBufCodecs.VAR_INT, AttachmentSyncPredicate.targetOnly()));
    public static final AttachmentType<Integer> RECOVERY_FADE_FROM = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(OrbisCraft.MOD_ID, "recovery_fade_from"),
            b -> b.initializer(() -> 0).persistent(Codec.INT)
                    .syncWith(ByteBufCodecs.VAR_INT, AttachmentSyncPredicate.targetOnly()));
    public static final AttachmentType<Boolean> RECOVERED_FROM_PHASE_TWO = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(OrbisCraft.MOD_ID, "recovered_from_phase_two"),
            b -> b.initializer(() -> false).persistent(Codec.BOOL)
                    .syncWith(ByteBufCodecs.BOOL, AttachmentSyncPredicate.targetOnly()));
    public static final AttachmentType<Boolean> PRESSURE_WARNING_ACTIVE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(OrbisCraft.MOD_ID, "pressure_warning_active"),
            b -> b.initializer(() -> false)
                    .syncWith(ByteBufCodecs.BOOL, AttachmentSyncPredicate.targetOnly()));

    private PlayerAirSystem() {}

    public static void register() {
        ServerTickEvents.END_LEVEL_TICK.register(PlayerAirSystem::tickLevel);
        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> resetPlayer(newPlayer));
    }

    public static boolean hasNoAtmosphere(Level level, BlockPos pos) {
        return level != null && pos != null
                && (level.dimension().equals(ModDimensions.SPACE)
                    || level.getBiome(pos).is(ModBiomeTags.NO_ATMOSPHERE));
    }

    /**
     * Life support only works when all four space suit pieces are equipped.
     * An incomplete suit is treated as having no functioning helmet.
     */
    /** The visual helmet overlay only depends on the helmet item itself. */
    public static boolean isWearingSpaceHelmet(net.minecraft.world.entity.LivingEntity player) {
        return player.getItemBySlot(EquipmentSlot.HEAD).is(ModItems.SPACE_HELMET);
    }

    public static boolean isWearingCompleteSpaceSuit(net.minecraft.world.entity.LivingEntity player) {
        return isFunctionalSuitPiece(player.getItemBySlot(EquipmentSlot.HEAD), ModItems.SPACE_HELMET)
                && isFunctionalSuitPiece(player.getItemBySlot(EquipmentSlot.CHEST), ModItems.SPACE_CHESTPLATE)
                && isFunctionalSuitPiece(player.getItemBySlot(EquipmentSlot.LEGS), ModItems.SPACE_LEGGINGS)
                && isFunctionalSuitPiece(player.getItemBySlot(EquipmentSlot.FEET), ModItems.SPACE_BOOTS);
    }

    private static boolean isFunctionalSuitPiece(net.minecraft.world.item.ItemStack stack, net.minecraft.world.item.Item expected) {
        return stack.is(expected) && !stack.isBroken();
    }

    /** Starts or refreshes a short pressure-loss warning for an affected player. */
    public static void triggerPressureWarning(ServerPlayer player) {
        if (player == null) {
            return;
        }
        PRESSURE_WARNING_TIMERS.put(player, PRESSURE_WARNING_DURATION_TICKS);
        setBooleanIfNeeded(player, PRESSURE_WARNING_ACTIVE, true);
    }

    private static void tickPressureWarning(ServerPlayer player) {
        Integer remaining = PRESSURE_WARNING_TIMERS.get(player);
        if (remaining == null) {
            return;
        }
        if (remaining <= 1) {
            PRESSURE_WARNING_TIMERS.remove(player);
            setBooleanIfNeeded(player, PRESSURE_WARNING_ACTIVE, false);
        } else {
            PRESSURE_WARNING_TIMERS.put(player, remaining - 1);
        }
    }

    private static void clearPressureWarning(ServerPlayer player) {
        PRESSURE_WARNING_TIMERS.remove(player);
        setBooleanIfNeeded(player, PRESSURE_WARNING_ACTIVE, false);
    }

    private static void tickLevel(ServerLevel level) {
        for (ServerPlayer player : level.players()) {
            tickPressureWarning(player);
            if (!player.isAlive() || player.isCreative() || player.isSpectator()
                    || !hasNoAtmosphere(level, player.blockPosition())) {
                resetPlayer(player);
                continue;
            }
            tickPlayer(level, player, player.blockPosition());
        }
    }

    private static void tickPlayer(ServerLevel level, ServerPlayer player, BlockPos pos) {
        boolean completeSuit = isWearingCompleteSpaceSuit(player);
        boolean breathable = RoomScanTracker.isPositionInOxygenatedRoom(level, pos);
        int oxygen = player.getAttachedOrCreate(SUIT_OXYGEN);
        int asphyxia = player.getAttachedOrCreate(ASPHYXIATION_TICKS);
        int recovery = player.getAttachedOrCreate(RECOVERY_TICKS);

        if (breathable) {
            int refilled = Math.min(MAX_OXYGEN, oxygen + OXYGEN_REFILL_PER_TICK);
            setInt(player, SUIT_OXYGEN, oxygen, refilled);
            if (asphyxia > 0) {
                beginRecovery(player, asphyxia);
                applySlowdown(player);
            } else if (recovery > 0) {
                advanceRecovery(player, recovery);
            } else removeSlowdown(player);
            return;
        }

        if (completeSuit && oxygen > 0) {
            int remaining = oxygen - 1;
            player.setAttached(SUIT_OXYGEN, remaining);
            if (asphyxia > 0) {
                beginRecovery(player, asphyxia);
                applySlowdown(player);
            } else if (recovery > 0) {
                advanceRecovery(player, recovery);
            } else if (remaining == 0) {
                if (advanceAsphyxiation(level, player, true, 0) > 0) applySlowdown(player);
            } else removeSlowdown(player);
            return;
        }

        if (recovery > 0) {
            clearRecovery(player);
            asphyxia = 0;
        }
        if (advanceAsphyxiation(level, player, completeSuit, asphyxia) > 0) applySlowdown(player);
        else removeSlowdown(player);
    }

    private static int advanceAsphyxiation(ServerLevel level, ServerPlayer player, boolean helmet, int current) {
        int next = current <= 0 ? 1 : current + 1;
        if (current <= 0) {
            clearRecovery(player);
            player.setAttached(ASPHYXIATION_AUDIBLE, helmet);
        }
        player.setAttached(ASPHYXIATION_TICKS, next);
        if (next >= DEATH_TICK) {
            resetPlayer(player);
            player.hurtServer(level, level.damageSources().fellOutOfWorld(), Float.MAX_VALUE);
            return 0;
        }
        return next;
    }

    private static void beginRecovery(ServerPlayer player, int previous) {
        boolean phaseTwo = previous >= PHASE_TWO_START_TICK
                && player.getAttachedOrElse(ASPHYXIATION_AUDIBLE, false);
        player.setAttached(RECOVERED_FROM_PHASE_TWO, phaseTwo);
        player.setAttached(RECOVERY_FADE_FROM, previous);
        player.setAttached(RECOVERY_TICKS, RECOVERY_DURATION_TICKS);
        player.setAttached(ASPHYXIATION_TICKS, 0);
    }

    private static void advanceRecovery(ServerPlayer player, int remaining) {
        int next = Math.max(0, remaining - 1);
        player.setAttached(RECOVERY_TICKS, next);
        if (next == 0) {
            clearRecovery(player);
            removeSlowdown(player);
        } else applySlowdown(player);
    }

    private static void applySlowdown(ServerPlayer player) {
        int asphyxia = player.getAttachedOrCreate(ASPHYXIATION_TICKS);
        int recovery = player.getAttachedOrCreate(RECOVERY_TICKS);
        double amount = 0.0D;
        if (asphyxia > 0) {
            amount = asphyxia < PHASE_TWO_START_TICK
                    ? 0.75D * Math.min(1.0D, (asphyxia - 1.0D) / PHASE_ONE_TICKS)
                    : 0.92D;
        } else if (recovery > 0) {
            int start = player.getAttachedOrCreate(RECOVERY_FADE_FROM);
            double initial = start >= PHASE_TWO_START_TICK ? 0.92D
                    : 0.75D * Math.min(1.0D, Math.max(0.0D, (start - 1.0D) / PHASE_ONE_TICKS));
            amount = initial * recovery / RECOVERY_DURATION_TICKS;
        }
        var attribute = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (attribute == null || amount <= 0.0D) {
            removeSlowdown(player);
            return;
        }
        attribute.addOrUpdateTransientModifier(new AttributeModifier(
                SLOWDOWN_ID, -Math.min(0.92D, amount), AttributeModifier.Operation.ADD_MULTIPLIED_BASE));
    }

    private static void removeSlowdown(ServerPlayer player) {
        var attribute = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (attribute != null) attribute.removeModifier(SLOWDOWN_ID);
    }

    private static void clearRecovery(ServerPlayer player) {
        setIntIfNeeded(player, RECOVERY_TICKS, 0);
        setIntIfNeeded(player, RECOVERY_FADE_FROM, 0);
        setBooleanIfNeeded(player, RECOVERED_FROM_PHASE_TWO, false);
        setBooleanIfNeeded(player, ASPHYXIATION_AUDIBLE, false);
    }

    private static void resetPlayer(ServerPlayer player) {
        clearPressureWarning(player);
        setIntIfNeeded(player, SUIT_OXYGEN, MAX_OXYGEN);
        setIntIfNeeded(player, ASPHYXIATION_TICKS, 0);
        setBooleanIfNeeded(player, ASPHYXIATION_AUDIBLE, false);
        clearRecovery(player);
        removeSlowdown(player);
    }

    private static void setInt(ServerPlayer p, AttachmentType<Integer> t, int oldValue, int value) {
        if (oldValue != value) p.setAttached(t, value);
    }
    private static void setIntIfNeeded(ServerPlayer p, AttachmentType<Integer> t, int value) {
        if (p.getAttachedOrElse(t, value) != value) p.setAttached(t, value);
    }
    private static void setBooleanIfNeeded(ServerPlayer p, AttachmentType<Boolean> t, boolean value) {
        if (p.getAttachedOrElse(t, value) != value) p.setAttached(t, value);
    }
}
