package dev.silverwall.orbiscraft.network;

import java.util.List;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Server-authored planetary data sent to a player seated at the pilot chair. */
public record PilotSeatMapPayload(
        String systemName,
        String starClass,
        boolean groundLaunchAvailable,
        List<PlanetData> planets
)
        implements CustomPacketPayload {
    private static final int MAX_PLANETS = 8;
    private static final int MAX_MOONS_PER_PLANET = 8;

    public static final Type<PilotSeatMapPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("orbiscraft", "pilot_seat_map_v2")
    );
    public static final StreamCodec<RegistryFriendlyByteBuf, PilotSeatMapPayload> CODEC =
            StreamCodec.of(PilotSeatMapPayload::write, PilotSeatMapPayload::read);

    public PilotSeatMapPayload {
        systemName = clean(systemName, 48);
        starClass = clean(starClass, 8);
        planets = planets == null ? List.of()
                : List.copyOf(planets.stream().limit(MAX_PLANETS).toList());
    }

    private static void write(RegistryFriendlyByteBuf buffer, PilotSeatMapPayload payload) {
        buffer.writeUtf(payload.systemName(), 48);
        buffer.writeUtf(payload.starClass(), 8);
        buffer.writeBoolean(payload.groundLaunchAvailable());
        buffer.writeVarInt(payload.planets().size());
        for (PlanetData planet : payload.planets()) {
            buffer.writeUtf(planet.name(), 48);
            buffer.writeVarInt(planet.orbitRadius());
            buffer.writeVarInt(planet.moons().size());
            for (MoonData moon : planet.moons()) {
                buffer.writeUtf(moon.name(), 48);
                buffer.writeVarInt(moon.orbitRadius());
            }
        }
    }

    private static PilotSeatMapPayload read(RegistryFriendlyByteBuf buffer) {
        String systemName = buffer.readUtf(48);
        String starClass = buffer.readUtf(8);
        boolean groundLaunchAvailable = buffer.readBoolean();
        int planetCount = checkedCount(buffer.readVarInt(), MAX_PLANETS, "planet");
        List<PlanetData> planets = new java.util.ArrayList<>(planetCount);
        for (int planetIndex = 0; planetIndex < planetCount; planetIndex++) {
            String name = buffer.readUtf(48);
            int orbitRadius = Math.max(1, buffer.readVarInt());
            int moonCount = checkedCount(buffer.readVarInt(), MAX_MOONS_PER_PLANET, "moon");
            List<MoonData> moons = new java.util.ArrayList<>(moonCount);
            for (int moonIndex = 0; moonIndex < moonCount; moonIndex++) {
                moons.add(new MoonData(buffer.readUtf(48), Math.max(1, buffer.readVarInt())));
            }
            planets.add(new PlanetData(name, orbitRadius, moons));
        }
        return new PilotSeatMapPayload(systemName, starClass, groundLaunchAvailable, planets);
    }

    private static int checkedCount(int value, int maximum, String kind) {
        if (value < 0 || value > maximum) {
            throw new IllegalArgumentException("Invalid pilot map " + kind + " count: " + value);
        }
        return value;
    }

    private static String clean(String value, int maxLength) {
        if (value == null) return "";
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    public static void register() {
        PayloadTypeRegistry.clientboundPlay().register(TYPE, CODEC);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public record PlanetData(String name, int orbitRadius, List<MoonData> moons) {
        public PlanetData {
            name = clean(name, 48);
            orbitRadius = Math.max(1, orbitRadius);
            moons = moons == null ? List.of()
                    : List.copyOf(moons.stream().limit(MAX_MOONS_PER_PLANET).toList());
        }
    }

    public record MoonData(String name, int orbitRadius) {
        public MoonData {
            name = clean(name, 48);
            orbitRadius = Math.max(1, orbitRadius);
        }
    }
}
