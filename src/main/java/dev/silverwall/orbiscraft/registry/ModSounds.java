package dev.silverwall.orbiscraft.registry;

import dev.silverwall.orbiscraft.OrbisCraft;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

/**
 * Sound events used by OrbisCraft.
 */
public final class ModSounds {
    private static final Identifier COMPRESSED_AIR_IN_VOID_ID = Identifier.fromNamespaceAndPath(
            OrbisCraft.MOD_ID,
            "compressed_air_in_void"
    );

    public static final SoundEvent COMPRESSED_AIR_IN_VOID = Registry.register(
            BuiltInRegistries.SOUND_EVENT,
            COMPRESSED_AIR_IN_VOID_ID,
            SoundEvent.createVariableRangeEvent(COMPRESSED_AIR_IN_VOID_ID)
    );

    private ModSounds() {
    }

    public static void initialize() {
        // Static registration happens when this class is first loaded.
    }
}
