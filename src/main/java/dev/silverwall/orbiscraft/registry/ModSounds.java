package dev.silverwall.orbiscraft.registry;

import dev.silverwall.orbiscraft.OrbisCraft;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

public final class ModSounds {
    public static final SoundEvent CALM_RESPIRATION = register("calm_respiration");
    public static final SoundEvent DISPAIR_RESPIRATION = register("dispair_respiration");
    public static final SoundEvent REGAIN_AIR_AFTER_ALMOST_DYING = register("regain_air_after_almost_dying");
    public static final SoundEvent COMPRESSED_AIR_IN_VOID = register("compressed_air_in_void");

    private ModSounds() {}
    private static SoundEvent register(String name) {
        Identifier id = Identifier.fromNamespaceAndPath(OrbisCraft.MOD_ID, name);
        return Registry.register(BuiltInRegistries.SOUND_EVENT, id, SoundEvent.createVariableRangeEvent(id));
    }
    public static void initialize() {}
}
