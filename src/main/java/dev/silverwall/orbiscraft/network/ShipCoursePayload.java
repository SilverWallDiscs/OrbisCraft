package dev.silverwall.orbiscraft.network;

import dev.silverwall.orbiscraft.space.OrbitalModel;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Rumbo actual de la nave, del servidor a los clientes. */
public record ShipCoursePayload(OrbitalModel.Course course) implements CustomPacketPayload {
    public static final Type<ShipCoursePayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("orbiscraft", "ship_course_v1"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ShipCoursePayload> CODEC =
            StreamCodec.of(ShipCoursePayload::write, ShipCoursePayload::read);

    private static void write(RegistryFriendlyByteBuf buffer, ShipCoursePayload payload) {
        writePlace(buffer, payload.course().from());
        writePlace(buffer, payload.course().to());
        buffer.writeVarLong(payload.course().start());
        buffer.writeVarLong(payload.course().duration());
    }

    private static ShipCoursePayload read(RegistryFriendlyByteBuf buffer) {
        return new ShipCoursePayload(new OrbitalModel.Course(
                readPlace(buffer), readPlace(buffer), buffer.readVarLong(), buffer.readVarLong()));
    }

    static void writePlace(RegistryFriendlyByteBuf buffer, OrbitalModel.Place place) {
        buffer.writeVarInt(place.body() == null ? 0 : place.body().ordinal() + 1);
        buffer.writeDouble(place.x());
        buffer.writeDouble(place.z());
    }

    static OrbitalModel.Place readPlace(RegistryFriendlyByteBuf buffer) {
        return new OrbitalModel.Place(OrbitalModel.Body.byIndex(buffer.readVarInt() - 1),
                buffer.readDouble(), buffer.readDouble());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
