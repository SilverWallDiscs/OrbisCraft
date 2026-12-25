package dev.silverwall.orbiscraft.space;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.silverwall.orbiscraft.OrbisCraft;
import dev.silverwall.orbiscraft.block.PilotSeatController;
import dev.silverwall.orbiscraft.block.ShipAscentSavedData;
import dev.silverwall.orbiscraft.network.ShipCoursePayload;
import dev.silverwall.orbiscraft.network.ShipDestinationPayload;
import dev.silverwall.orbiscraft.registry.ModDimensions;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/** Guarda dónde está la nave dentro del sistema solar y valida los viajes. */
public final class ShipCourseSavedData extends SavedData {
    private static final Codec<OrbitalModel.Place> PLACE = RecordCodecBuilder.create(i -> i.group(
            Codec.INT.optionalFieldOf("body", -1).forGetter(
                    (OrbitalModel.Place p) -> p.body() == null ? -1 : p.body().ordinal()),
            Codec.DOUBLE.optionalFieldOf("x", 0.0).forGetter(OrbitalModel.Place::x),
            Codec.DOUBLE.optionalFieldOf("z", 0.0).forGetter(OrbitalModel.Place::z)
    ).apply(i, (body, x, z) -> new OrbitalModel.Place(OrbitalModel.Body.byIndex(body), x, z)));

    private static final Codec<ShipCourseSavedData> CODEC = RecordCodecBuilder.create(i -> i.group(
            PLACE.fieldOf("from").forGetter((ShipCourseSavedData d) -> d.course.from()),
            PLACE.fieldOf("to").forGetter((ShipCourseSavedData d) -> d.course.to()),
            Codec.LONG.fieldOf("start").forGetter((ShipCourseSavedData d) -> d.course.start()),
            Codec.LONG.fieldOf("duration").forGetter((ShipCourseSavedData d) -> d.course.duration())
    ).apply(i, (from, to, start, duration) -> new ShipCourseSavedData(
            new OrbitalModel.Course(from, to, start, duration))));

    private static final SavedDataType<ShipCourseSavedData> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath(OrbisCraft.MOD_ID, "ship_course"),
            ShipCourseSavedData::new,
            CODEC,
            null
    );

    private OrbitalModel.Course course;

    public ShipCourseSavedData() {
        this(OrbitalModel.Course.HOME);
    }

    private ShipCourseSavedData(OrbitalModel.Course course) {
        this.course = course;
    }

    private static ShipCourseSavedData get(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    public static void register() {
        PayloadTypeRegistry.clientboundPlay().register(ShipCoursePayload.TYPE, ShipCoursePayload.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(
                ShipDestinationPayload.TYPE, ShipDestinationPayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(ShipDestinationPayload.TYPE, (payload, context) ->
                travel(context.player(), payload.place()));
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                ServerPlayNetworking.send(handler.getPlayer(),
                        new ShipCoursePayload(get(server).course)));
        // Cada despegue desde la Tierra llega a la órbita terrestre.
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (ShipAscentSavedData.get(server).isActive()
                    && !get(server).course.equals(OrbitalModel.Course.HOME)) {
                set(server, OrbitalModel.Course.HOME);
            }
        });
    }

    private static void travel(ServerPlayer player, OrbitalModel.Place to) {
        if (!player.level().dimension().equals(ModDimensions.SPACE)
                || !PilotSeatController.isPilotSeatMount(player.getVehicle())
                || !Double.isFinite(to.x()) || !Double.isFinite(to.z())
                || Math.hypot(to.x(), to.z()) > 320) {
            return;
        }
        if (to.body() != null) {
            to = OrbitalModel.Place.orbit(to.body());
        }
        MinecraftServer server = player.level().getServer();
        long now = server.overworld().getGameTime();
        OrbitalModel.Course current = get(server).course;
        // Un viaje en curso no se puede cambiar: evita saltos en el cielo.
        if (current.travelling(now) || to.equals(current.to())) {
            return;
        }
        set(server, new OrbitalModel.Course(current.to(), to, now,
                OrbitalModel.travelTicks(current.to(), to, now)));
    }

    private static void set(MinecraftServer server, OrbitalModel.Course course) {
        ShipCourseSavedData data = get(server);
        data.course = course;
        data.setDirty();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ServerPlayNetworking.send(player, new ShipCoursePayload(course));
        }
    }
}
