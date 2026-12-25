package dev.silverwall.orbiscraft.command;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.Locale;


import dev.silverwall.orbiscraft.OrbisCraft;
import net.minecraft.commands.arguments.DoubleArgument;
import net.minecraft.commands.arguments.IntegerArgument;
import dev.silverwall.orbiscraft.block.RoomScanTracker;
import dev.silverwall.orbiscraft.block.PilotSeatController;
import dev.silverwall.orbiscraft.block.ShipAscentSavedData;
import dev.silverwall.orbiscraft.block.ShipPlayerTransfer;
import dev.silverwall.orbiscraft.block.ShipBlueprint;
import dev.silverwall.orbiscraft.block.ShipTravelSavedData;
import dev.silverwall.orbiscraft.block.ShipLaunchSavedData;
import dev.silverwall.orbiscraft.block.ShipReplicaController;
import dev.silverwall.orbiscraft.registry.ModBlocks;
import dev.silverwall.orbiscraft.registry.ModDimensions;
import dev.silverwall.orbiscraft.space.SpaceCelestialManager;
import dev.silverwall.orbiscraft.space.StarSystemSavedData;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.DimensionArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

/**
 * Diagnostic commands for OrbisCraft survival systems and ship construction.
 */
public final class OrbisCraftCommands {
    private static final int ORBITAL_TARGET_Y = 1500;
    private static final int ORBITAL_ASCENT_TICKS = 1200;

    // Unique, short-lived ticket so cleanup cannot remove a vanilla portal ticket.
    private static final TicketType LANDING_PREFLIGHT_TICKET =
            new TicketType(12000L, TicketType.FLAG_LOADING);

    private OrbisCraftCommands() {
    }

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, environment) ->
                dispatcher.register(
                        Commands.literal("orbiscraft")
                                .then(Commands.literal("air")
                                        .executes(context -> {
                                            ServerPlayer player = context.getSource().getPlayerOrException();
                                            boolean breathable = RoomScanTracker.isPositionInOxygenatedRoom(
                                                    player.level(),
                                                    player.blockPosition()
                                            );

                                            context.getSource().sendSuccess(
                                                    () -> Component.translatable(
                                                            breathable
                                                                    ? "commands.orbiscraft.air.breathable"
                                                                    : "commands.orbiscraft.air.none"
                                                    ),
                                                    false
                                            );
                                            return 1;
                                        })
                                )
                                .then(spaceCommand())
                                .then(mapCommand())
                                .then(Commands.literal("ship")
                                        .then(ascentCommand())
                                        .then(Commands.literal("copy")
                                                .then(Commands.argument("seat", BlockPosArgument.blockPos())
                                                        .then(Commands.argument("target", BlockPosArgument.blockPos())
                                                                .executes(context -> {
                                                                    ServerPlayer player = context.getSource()
                                                                            .getPlayerOrException();
                                                                    ServerLevel level = context.getSource().getLevel();
                                                                    BlockPos seatPos = BlockPosArgument.getBlockPos(
                                                                            context, "seat");
                                                                    BlockPos targetAnchor = BlockPosArgument.getBlockPos(
                                                                            context, "target");

                                                                    if (!isOperator(player, context.getSource().getServer())) {
                                                                        context.getSource().sendFailure(
                                                                                Component.translatable(
                                                                                        "message.orbiscraft.ship.copy.permission"));
                                                                        return 0;
                                                                    }

                                                                    ShipBlueprint.CopyResult result =
                                                                            ShipBlueprint.copy(level, seatPos, targetAnchor);

                                                                    Component message = result.success()
                                                                            ? Component.translatable(
                                                                                    "message.orbiscraft.ship.copy.success",
                                                                                    result.copiedBlocks(),
                                                                                    result.copiedBlockEntities(),
                                                                                    result.copiedEntities())
                                                                            : copyFailureMessage(result.failure());

                                                                    context.getSource().sendSuccess(() -> message, false);
                                                                    return result.success() ? 1 : 0;
                                                                })
                                                        )
                                                )
                                        )
                                        .then(Commands.literal("travel")
                                                .then(Commands.literal("status")
                                                        .executes(context -> {
                                                            ServerPlayer player = context.getSource().getPlayerOrException();
                                                            if (!isOperator(player, context.getSource().getServer())) {
                                                                context.getSource().sendFailure(Component.translatable(
                                                                        "message.orbiscraft.ship.travel.permission"));
                                                                return 0;
                                                            }

                                                            ShipTravelSavedData data = ShipTravelSavedData.get(
                                                                    context.getSource().getServer());
                                                            Component message;
                                                            if (!data.hasRecord()) {
                                                                message = Component.translatable(
                                                                        "message.orbiscraft.ship.travel.empty");
                                                            } else {
                                                                message = Component.translatable(
                                                                        "message.orbiscraft.ship.travel.status",
                                                                        data.getPhase(),
                                                                        data.getSourceDimension(),
                                                                        formatPos(data.getSourceAnchor()),
                                                                        data.getDestinationDimension(),
                                                                        formatPos(data.getDestinationAnchor()),
                                                                        data.getElapsedSeconds(),
                                                                        data.getDurationSeconds(),
                                                                        data.getProgressPercent(),
                                                                        data.isActive()
                                                                );
                                                            }

                                                            context.getSource().sendSuccess(() -> message, false);
                                                            context.getSource().sendSuccess(
                                                                    () -> Component.translatable(
                                                                            "message.orbiscraft.ship.travel.recovery_status",
                                                                            data.getCompletedTrips(),
                                                                            data.getConsecutiveTrips(),
                                                                            data.getPendingPlayerTransfers()
                                                                    ),
                                                                    false
                                                            );
                                                            return 1;
                                                        })
                                                )
                                                .then(Commands.literal("debug")
                                                        .then(Commands.literal("start")
                                                                .then(Commands.argument("sourceDimension",
                                                                                DimensionArgument.dimension())
                                                                        .then(Commands.argument("sourceAnchor",
                                                                                        BlockPosArgument.blockPos())
                                                                                .then(Commands.argument("destinationDimension",
                                                                                                DimensionArgument.dimension())
                                                                                        .then(Commands.argument("destinationAnchor",
                                                                                                        BlockPosArgument.blockPos())
                                                                                                .then(Commands.argument("durationTicks",
                                                                                                                IntegerArgument.integer(20, 72000))
                                                                                                        .executes(context -> {
                                                                                                            ServerPlayer player = context.getSource()
                                                                                                                    .getPlayerOrException();
                                                                                                            if (!isOperator(player, context.getSource().getServer())) {
                                                                                                                context.getSource().sendFailure(
                                                                                                                        Component.translatable(
                                                                                                                                "message.orbiscraft.ship.travel.permission"));
                                                                                                                return 0;
                                                                                                            }

                                                                                                            ServerLevel sourceLevel = DimensionArgument.getDimension(
                                                                                                                    context, "sourceDimension");
                                                                                                            ServerLevel destinationLevel = DimensionArgument.getDimension(
                                                                                                                    context, "destinationDimension");
                                                                                                            if (player.level() != sourceLevel) {
                                                                                                                context.getSource().sendFailure(
                                                                                                                        Component.translatable(
                                                                                                                                "message.orbiscraft.ship.travel.source_dimension_required"));
                                                                                                                return 0;
                                                                                                            }

                                                                                                            if (sourceLevel == destinationLevel) {
                                                                                                                context.getSource().sendFailure(
                                                                                                                        Component.translatable("message.orbiscraft.ship.travel.same_dimension"));
                                                                                                                return 0;
                                                                                                            }

                                                                                                            BlockPos sourceAnchor =
                                                                                                                    BlockPosArgument.getBlockPos(
                                                                                                                            context, "sourceAnchor");
                                                                                                            BlockPos destinationAnchor =
                                                                                                                    BlockPosArgument.getBlockPos(
                                                                                                                            context, "destinationAnchor");
                                                                                                            int durationTicks = IntegerArgument.getInteger(
                                                                                                                    context, "durationTicks");

                                                                                                            ShipBlueprint.DestinationPlan plan =
                                                                                                                    ShipBlueprint.prepareDestination(
                                                                                                                            sourceLevel,
                                                                                                                            sourceAnchor,
                                                                                                                            destinationLevel,
                                                                                                                            destinationAnchor
                                                                                                                    );
                                                                                                            if (!plan.success()) {
                                                                                                                context.getSource().sendFailure(
                                                                                                                        travelDestinationFailureMessage(plan.failure())
                                                                                                                );
                                                                                                                return 0;
                                                                                                            }

                                                                                                            startTravelDestinationPreflight(
                                                                                                                    context.getSource(),
                                                                                                                    destinationLevel,
                                                                                                                    destinationAnchor,
                                                                                                                    plan,
                                                                                                                    sourceLevel.dimension().identifier().toString(),
                                                                                                                    destinationLevel.dimension().identifier().toString(),
                                                                                                                    sourceAnchor,
                                                                                                                    durationTicks
                                                                                                            );
                                                                                                            return 1;
                                                                                                        })
                                                                                                )
                                                                                        )
                                                                                )
                                                                        )
                                                                )
                                                        )
                                                        .then(replicaCommand())
                                                        .then(Commands.literal("clear")
                                                                .executes(context -> {
                                                                    ServerPlayer player = context.getSource()
                                                                            .getPlayerOrException();
                                                                    if (!isOperator(player, context.getSource().getServer())) {
                                                                        context.getSource().sendFailure(Component.translatable(
                                                                                "message.orbiscraft.ship.travel.permission"));
                                                                        return 0;
                                                                    }

                                                                    boolean cleared = ShipTravelSavedData.get(
                                                                            context.getSource().getServer()).clear(
                                                                            context.getSource().getServer());
                                                                    if (!cleared) {
                                                                        context.getSource().sendFailure(Component.translatable(
                                                                                "message.orbiscraft.ship.travel.clear_blocked"));
                                                                        return 0;
                                                                    }
                                                                    context.getSource().sendSuccess(
                                                                            () -> Component.translatable(
                                                                                    "message.orbiscraft.ship.travel.cleared"),
                                                                            false
                                                                    );
                                                                    return 1;
                                                                })
                                                        )
                                                )
                                        )
                                        .then(Commands.literal("launch")
                                                .then(replicaCommand())
                                                .then(ascentCommand())
                                                .then(Commands.literal("status")
                                                        .executes(context -> {
                                                            ServerPlayer player = context.getSource().getPlayerOrException();
                                                            if (!isOperator(player, context.getSource().getServer())) {
                                                                context.getSource().sendFailure(Component.translatable(
                                                                        "message.orbiscraft.ship.travel.permission"));
                                                                return 0;
                                                            }

                                                            ShipLaunchSavedData data = ShipLaunchSavedData.get(
                                                                    context.getSource().getServer());
                                                            if (!data.hasRecord()) {
                                                                context.getSource().sendSuccess(() -> Component.translatable(
                                                                        "message.orbiscraft.ship.launch.empty"), false);
                                                            } else {
                                                                context.getSource().sendSuccess(() -> Component.translatable(
                                                                        "message.orbiscraft.ship.launch.status",
                                                                        data.getPhase(),
                                                                        data.getSourceDimension(),
                                                                        formatPos(data.getSourceAnchor()),
                                                                        data.getThrusterCount(),
                                                                        data.getElapsedSeconds(),
                                                                        data.getDurationSeconds(),
                                                                        data.getProgressPercent(),
                                                                        data.isActive()), false);
                                                            }
                                                            return 1;
                                                        })
                                                )
                                                .then(Commands.literal("debug")
                                                        .then(Commands.literal("ignite")
                                                                .then(Commands.argument("anchor", BlockPosArgument.blockPos())
                                                                        .then(Commands.argument("durationTicks",
                                                                                        IntegerArgument.integer(20, 1200))
                                                                                .executes(context -> {
                                                                                    ServerPlayer player = context.getSource()
                                                                                            .getPlayerOrException();
                                                                                    MinecraftServer server = context.getSource().getServer();
                                                                                    if (!isOperator(player, server)) {
                                                                                        context.getSource().sendFailure(Component.translatable(
                                                                                                "message.orbiscraft.ship.travel.permission"));
                                                                                        return 0;
                                                                                    }

                                                                                    ServerLevel level = context.getSource().getLevel();
                                                                                    BlockPos anchor = BlockPosArgument.getBlockPos(
                                                                                            context, "anchor");
                                                                                    int durationTicks = IntegerArgument.getInteger(
                                                                                            context, "durationTicks");

                                                                                    ShipBlueprint.LaunchPlan plan =
                                                                                            ShipBlueprint.prepareLaunch(level, anchor);
                                                                                    if (!plan.success()) {
                                                                                        String key = switch (plan.failure()) {
                                                                                            case NO_ANCHOR -> "message.orbiscraft.ship.launch.no_anchor";
                                                                                            case NO_PILOT_SEAT -> "message.orbiscraft.ship.launch.no_seat";
                                                                                            case SOURCE_UNLOADED_CHUNK, UNLOADED_CHUNK ->
                                                                                                    "message.orbiscraft.ship.launch.unloaded";
                                                                                            case TOO_LARGE -> "message.orbiscraft.ship.launch.too_large";
                                                                                            case TOO_MANY_ENTITIES -> "message.orbiscraft.ship.launch.too_many_entities";
                                                                                            case NO_THRUSTERS -> "message.orbiscraft.ship.launch.no_thrusters";
                                                                                            default -> "message.orbiscraft.ship.launch.invalid";
                                                                                        };
                                                                                        context.getSource().sendFailure(Component.translatable(key));
                                                                                        return 0;
                                                                                    }

                                                                                    ShipLaunchSavedData data = ShipLaunchSavedData.get(server);
                                                                                    if (!data.beginIgnition(
                                                                                            level.dimension().identifier().toString(),
                                                                                            anchor,
                                                                                            plan.thrusterPositions(),
                                                                                            durationTicks,
                                                                                            server.overworld().getGameTime())) {
                                                                                        context.getSource().sendFailure(Component.translatable(
                                                                                                "message.orbiscraft.ship.launch.already_active"));
                                                                                        return 0;
                                                                                    }

                                                                                    context.getSource().sendSuccess(() -> Component.translatable(
                                                                                            "message.orbiscraft.ship.launch.started",
                                                                                            plan.connectedBlocks(),
                                                                                            plan.thrusterPositions().size(),
                                                                                            durationTicks / 20), false);
                                                                                    return 1;
                                                                                })
                                                                        )
                                                                )
                                                        )
                                                        .then(Commands.literal("clear")
                                                                .executes(context -> {
                                                                    ServerPlayer player = context.getSource()
                                                                            .getPlayerOrException();
                                                                    if (!isOperator(player, context.getSource().getServer())) {
                                                                        context.getSource().sendFailure(Component.translatable(
                                                                                "message.orbiscraft.ship.travel.permission"));
                                                                        return 0;
                                                                    }
                                                                    ShipLaunchSavedData.get(
                                                                            context.getSource().getServer()).clear();
                                                                    context.getSource().sendSuccess(() -> Component.translatable(
                                                                            "message.orbiscraft.ship.launch.cleared"), false);
                                                                    return 1;
                                                                })
                                                        )
                                                )
                                        )
                                )
                )
        );
    }


    /**
     * Read-only diagnostics for the seed-generated galaxy. The future map GUI
     * reads the same persistent catalogue directly from StarSystemSavedData.
     */
    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> mapCommand() {
        return Commands.literal("map")
                .executes(context -> showMapSummary(context.getSource()))
                .then(Commands.literal("systems")
                        .executes(context -> showMapSystems(context.getSource()))
                )
                .then(Commands.literal("system")
                        .then(Commands.argument("index",
                                        IntegerArgument.integer(0, StarSystemSavedData.SYSTEM_COUNT - 1))
                                .executes(context -> showMapSystem(
                                        context.getSource(),
                                        IntegerArgument.getInteger(context, "index")
                                ))
                        )
                )
                .then(Commands.literal("verify")
                        .executes(context -> {
                            CommandSourceStack source = context.getSource();
                            StarSystemSavedData catalogue =
                                    StarSystemSavedData.initialize(source.getServer());
                            if (!catalogue.verifyDeterminism()) {
                                source.sendFailure(Component.literal(
                                        "Galaxy catalogue verification failed: saved data differs from the seed generator."));
                                return 0;
                            }
                            source.sendSuccess(() -> Component.literal(
                                    "Galaxy catalogue verified: seed, generator version, systems, planets and moons match."),
                                    false);
                            return 1;
                        })
                );
    }

    private static int showMapSummary(CommandSourceStack source) {
        StarSystemSavedData catalogue = StarSystemSavedData.initialize(source.getServer());
        source.sendSuccess(() -> Component.literal(String.format(
                Locale.ROOT,
                "OrbisCraft galaxy | seed %d | generator v%d | %d systems | %d planets | %d moons",
                catalogue.worldSeed(),
                catalogue.generatorVersion(),
                catalogue.systems().size(),
                catalogue.planetCount(),
                catalogue.moonCount()
        )), false);
        source.sendSuccess(() -> Component.literal(
                "Use /orbiscraft map systems, /orbiscraft map system <index>, or /orbiscraft map verify."),
                false);
        return catalogue.isGenerated() ? 1 : 0;
    }

    private static int showMapSystems(CommandSourceStack source) {
        StarSystemSavedData catalogue = StarSystemSavedData.initialize(source.getServer());
        source.sendSuccess(() -> Component.literal("Generated star systems:"), false);
        for (int index = 0; index < catalogue.systems().size(); index++) {
            final int systemIndex = index;
            StarSystemSavedData.StarSystem system = catalogue.systems().get(index);
            source.sendSuccess(() -> Component.literal(String.format(
                    Locale.ROOT,
                    "#%02d %s [%s] map=(%d,%d) planets=%d moons=%d",
                    systemIndex,
                    system.name(),
                    system.starClass(),
                    system.mapX(),
                    system.mapZ(),
                    system.planets().size(),
                    system.moonCount()
            )), false);
        }
        return catalogue.systems().size();
    }

    private static int showMapSystem(CommandSourceStack source, int index) {
        StarSystemSavedData catalogue = StarSystemSavedData.initialize(source.getServer());
        StarSystemSavedData.StarSystem system = catalogue.system(index);
        if (system == null) {
            source.sendFailure(Component.literal("Unknown star system index: " + index));
            return 0;
        }

        source.sendSuccess(() -> Component.literal(String.format(
                Locale.ROOT,
                "%s (%s) | id=%s | map=(%d,%d)",
                system.name(),
                system.starClass(),
                system.id(),
                system.mapX(),
                system.mapZ()
        )), false);

        for (StarSystemSavedData.Planet planet : system.planets()) {
            source.sendSuccess(() -> Component.literal(String.format(
                    Locale.ROOT,
                    "  %s | orbit %d | radius %d | moons %d | id=%s",
                    planet.name(),
                    planet.orbitIndex(),
                    planet.orbitRadius(),
                    planet.moons().size(),
                    planet.id()
            )), false);
            for (StarSystemSavedData.Moon moon : planet.moons()) {
                source.sendSuccess(() -> Component.literal(String.format(
                        Locale.ROOT,
                        "    - %s | orbit %d | radius %d | id=%s",
                        moon.name(),
                        moon.orbitIndex(),
                        moon.orbitRadius(),
                        moon.id()
                )), false);
            }
        }
        return 1;
    }

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> spaceCommand() {
        return Commands.literal("space")
                .then(Commands.literal("info")
                        .executes(context -> {
                            CommandSourceStack source = context.getSource();
                            if (!canManageSpace(source)) {
                                source.sendFailure(Component.literal("Solo los operadores pueden ajustar el cielo."));
                                return 0;
                            }

                            long gameTime = source.getServer().overworld().getGameTime();
                            source.sendSuccess(() -> Component.literal("§bOrbisCraft - valores del cielo:"), false);
                            for (SpaceCelestialManager.Body body : SpaceCelestialManager.Body.values()) {
                                SpaceCelestialManager.Pose pose = SpaceCelestialManager.current(body, gameTime);
                                source.sendSuccess(() -> Component.literal(String.format(
                                        Locale.ROOT,
                                        "§f%s: yaw %.2f°, pitch %.2f°, size %.2f, spin %.2f°",
                                        body.id(),
                                        pose.yaw(),
                                        pose.pitch(),
                                        pose.size(),
                                        pose.spin()
                                )), false);
                            }
                            return 1;
                        })
                )
                .then(Commands.literal("move")
                        .then(spaceBodyCommand(SpaceCelestialManager.Body.EARTH))
                        .then(spaceBodyCommand(SpaceCelestialManager.Body.MOON))
                        .then(spaceBodyCommand(SpaceCelestialManager.Body.SUN))
                        .then(spaceBodyCommand(SpaceCelestialManager.Body.SKYBOX)
                                .then(skyboxAimCommand(SpaceCelestialManager.Body.MOON))
                                .then(skyboxAimCommand(SpaceCelestialManager.Body.EARTH))
                                .then(skyboxAimCommand(SpaceCelestialManager.Body.SUN)))
                );
    }

    /**
     * Minecraft 26.4 requires serializable native command arguments. The body
     * is therefore a literal node (earth/moon/sun/skybox), not a Brigadier string argument.
     */
    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> spaceBodyCommand(
            SpaceCelestialManager.Body body
    ) {
        return Commands.literal(body.id())
                .then(Commands.literal("size")
                        .then(Commands.argument("size", DoubleArgument.doubleArg(0.1D, 200.0D))
                                .then(Commands.argument("durationTicks", IntegerArgument.integer(1, 72000))
                                        .executes(context -> {
                                            CommandSourceStack source = context.getSource();
                                            SpaceCelestialManager.Pose current = currentSpacePose(source, body);
                                            SpaceCelestialManager.Pose target = new SpaceCelestialManager.Pose(
                                                    current.yaw(),
                                                    current.pitch(),
                                                    (float) DoubleArgument.getDouble(context, "size"),
                                                    current.spin()
                                            );
                                            return applySpaceMove(source, body, target,
                                                    IntegerArgument.getInteger(context, "durationTicks"));
                                        })
                                )
                        )
                )
                .then(Commands.literal("pos")
                        .then(Commands.argument("yaw", DoubleArgument.doubleArg(-3600.0D, 3600.0D))
                                .then(Commands.argument("pitch", DoubleArgument.doubleArg(-90.0D, 90.0D))
                                        .then(Commands.argument("durationTicks", IntegerArgument.integer(1, 72000))
                                                .executes(context -> {
                                                    CommandSourceStack source = context.getSource();
                                                    SpaceCelestialManager.Pose current = currentSpacePose(source, body);
                                                    SpaceCelestialManager.Pose target = new SpaceCelestialManager.Pose(
                                                            (float) DoubleArgument.getDouble(context, "yaw"),
                                                            (float) DoubleArgument.getDouble(context, "pitch"),
                                                            current.size(),
                                                            current.spin()
                                                    );
                                                    return applySpaceMove(source, body, target,
                                                            IntegerArgument.getInteger(context, "durationTicks"));
                                                })
                                        )
                                )
                        )
                )
                .then(Commands.literal("by")
                        .then(Commands.argument("yawOffset", DoubleArgument.doubleArg(-3600.0D, 3600.0D))
                                .then(Commands.argument("pitchOffset", DoubleArgument.doubleArg(-180.0D, 180.0D))
                                        .then(Commands.argument("durationTicks", IntegerArgument.integer(1, 72000))
                                                .executes(context -> {
                                                    CommandSourceStack source = context.getSource();
                                                    SpaceCelestialManager.Pose current = currentSpacePose(source, body);
                                                    SpaceCelestialManager.Pose target = new SpaceCelestialManager.Pose(
                                                            current.yaw() + (float) DoubleArgument.getDouble(context, "yawOffset"),
                                                            current.pitch() + (float) DoubleArgument.getDouble(context, "pitchOffset"),
                                                            current.size(),
                                                            current.spin()
                                                    );
                                                    return applySpaceMove(source, body, target,
                                                            IntegerArgument.getInteger(context, "durationTicks"));
                                                })
                                        )
                                )
                        )
                )
                .then(Commands.literal("here")
                        .then(Commands.argument("durationTicks", IntegerArgument.integer(1, 72000))
                                .executes(context -> {
                                    CommandSourceStack source = context.getSource();
                                    if (!(source.getEntity() instanceof ServerPlayer player)) {
                                        source.sendFailure(Component.literal(
                                                "Este comando necesita que lo ejecute un jugador."));
                                        return 0;
                                    }
                                    var look = player.getLookAngle();
                                    // Planets are placed relative to the sky, so undo its rotation.
                                    if (body != SpaceCelestialManager.Body.SKYBOX) {
                                        var local = SpaceCelestialManager.toSkyLocal(
                                                currentSpacePose(source, SpaceCelestialManager.Body.SKYBOX),
                                                (float) look.x, (float) look.y, (float) look.z);
                                        look = new net.minecraft.world.phys.Vec3(local.x, local.y, local.z);
                                    }
                                    float yaw = (float) Math.toDegrees(Math.atan2(-look.x, look.z));
                                    float pitch = (float) Math.toDegrees(Math.asin(
                                            -Math.max(-1.0D, Math.min(1.0D, look.y))));
                                    SpaceCelestialManager.Pose current = currentSpacePose(source, body);
                                    SpaceCelestialManager.Pose target = new SpaceCelestialManager.Pose(
                                            yaw, pitch, current.size(), current.spin());
                                    return applySpaceMove(source, body, target,
                                            IntegerArgument.getInteger(context, "durationTicks"));
                                })
                        )
                )
                .then(Commands.literal("spin")
                        .then(Commands.argument("degrees", DoubleArgument.doubleArg(-36000.0D, 36000.0D))
                                .then(Commands.argument("durationTicks", IntegerArgument.integer(1, 72000))
                                        .executes(context -> {
                                            CommandSourceStack source = context.getSource();
                                            SpaceCelestialManager.Pose current = currentSpacePose(source, body);
                                            SpaceCelestialManager.Pose target = new SpaceCelestialManager.Pose(
                                                    current.yaw(),
                                                    current.pitch(),
                                                    current.size(),
                                                    (float) DoubleArgument.getDouble(context, "degrees")
                                            );
                                            return applySpaceMove(source, body, target,
                                                    IntegerArgument.getInteger(context, "durationTicks"));
                                        })
                                )
                        )
                )
                .then(Commands.literal("reset")
                        .executes(context -> applySpaceMove(
                                context.getSource(),
                                body,
                                body.defaultPose(),
                                100
                        ))
                );
    }

    /** "skybox <body> here": turns the whole sky until that body is where the player looks. */
    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> skyboxAimCommand(
            SpaceCelestialManager.Body body
    ) {
        return Commands.literal(body.id())
                .then(Commands.literal("here")
                        .then(Commands.argument("durationTicks", IntegerArgument.integer(1, 72000))
                                .executes(context -> {
                                    CommandSourceStack source = context.getSource();
                                    if (!(source.getEntity() instanceof ServerPlayer player)) {
                                        source.sendFailure(Component.literal(
                                                "Este comando necesita que lo ejecute un jugador."));
                                        return 0;
                                    }
                                    var look = player.getLookAngle();
                                    SpaceCelestialManager.Pose sky = currentSpacePose(
                                            source, SpaceCelestialManager.Body.SKYBOX);
                                    SpaceCelestialManager.Pose pose = currentSpacePose(source, body);
                                    SpaceCelestialManager.Pose target = SpaceCelestialManager.aimSky(
                                            sky, pose,
                                            (float) look.x, (float) look.y, (float) look.z);
                                    int result = applySpaceMove(source, SpaceCelestialManager.Body.SKYBOX,
                                            target, IntegerArgument.getInteger(context, "durationTicks"));
                                    if (result > 0) {
                                        source.sendSuccess(() -> Component.literal(String.format(
                                                Locale.ROOT,
                                                "%s quedará donde miras: yaw %.2f°, pitch %.2f°, size %.2f.",
                                                body.id(),
                                                Math.toDegrees(Math.atan2(-look.x, look.z)),
                                                Math.toDegrees(Math.asin(
                                                        -Math.max(-1.0D, Math.min(1.0D, look.y)))),
                                                pose.size()
                                        )), false);
                                    }
                                    return result;
                                })
                        )
                );
    }

    private static SpaceCelestialManager.Pose currentSpacePose(
            CommandSourceStack source,
            SpaceCelestialManager.Body body
    ) {
        return SpaceCelestialManager.current(body, source.getServer().overworld().getGameTime());
    }

    private static boolean canManageSpace(CommandSourceStack source) {
        if (source.getEntity() instanceof ServerPlayer player) {
            return isOperator(player, source.getServer());
        }
        return source.getEntity() == null;
    }

    private static int applySpaceMove(
            CommandSourceStack source,
            SpaceCelestialManager.Body body,
            SpaceCelestialManager.Pose target,
            int durationTicks
    ) {
        if (!canManageSpace(source)) {
            source.sendFailure(Component.literal("Solo los operadores pueden ajustar el cielo."));
            return 0;
        }
        SpaceCelestialManager.move(source.getServer(), body, target, durationTicks);
        source.sendSuccess(() -> Component.literal(String.format(
                Locale.ROOT,
                "Ajustando %s: yaw %.2f°, pitch %.2f°, size %.2f, spin %.2f° en %.2f s.",
                body.id(),
                SpaceCelestialManager.normalizeYaw(target.yaw()),
                Math.max(-90.0F, Math.min(90.0F, target.pitch())),
                Math.max(0.1F, Math.min(200.0F, target.size())),
                target.spin(),
                durationTicks / 20.0D
        )), false);
        return 1;
    }

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> replicaCommand() {
        return Commands.literal("replica")
                .then(Commands.literal("start")
                        .then(Commands.argument("anchor", BlockPosArgument.blockPos())
                                .executes(context -> {
                                    ServerPlayer player = context.getSource().getPlayerOrException();
                                    MinecraftServer server = context.getSource().getServer();
                                    if (!isOperator(player, server)) {
                                        context.getSource().sendFailure(Component.translatable(
                                                "message.orbiscraft.ship.travel.permission"));
                                        return 0;
                                    }

                                    ServerLevel level = context.getSource().getLevel();
                                    BlockPos anchor = BlockPosArgument.getBlockPos(context, "anchor");
                                    ShipBlueprint.ReplicaPlan plan = ShipBlueprint.prepareReplica(level, anchor);
                                    if (!plan.success()) {
                                        String key = switch (plan.failure()) {
                                            case NO_ANCHOR -> "message.orbiscraft.ship.launch.no_anchor";
                                            case NO_PILOT_SEAT -> "message.orbiscraft.ship.launch.no_seat";
                                            case SOURCE_UNLOADED_CHUNK, UNLOADED_CHUNK ->
                                                    "message.orbiscraft.ship.launch.unloaded";
                                            case TOO_LARGE -> "message.orbiscraft.ship.launch.too_large";
                                            case TOO_MANY_ENTITIES ->
                                                    "message.orbiscraft.ship.launch.too_many_entities";
                                            default -> "message.orbiscraft.ship.replica.invalid";
                                        };
                                        context.getSource().sendFailure(Component.translatable(key));
                                        return 0;
                                    }

                                    int recipients = ShipReplicaController.start(level, anchor, plan.blocks(), plan.entities());
                                    context.getSource().sendSuccess(() -> Component.translatable(
                                            "message.orbiscraft.ship.replica.started",
                                            plan.connectedBlocks(), recipients), false);
                                    return 1;
                                })
                        )
                )
                .then(Commands.literal("stop")
                        .executes(context -> {
                            ServerPlayer player = context.getSource().getPlayerOrException();
                            MinecraftServer server = context.getSource().getServer();
                            if (!isOperator(player, server)) {
                                context.getSource().sendFailure(Component.translatable(
                                        "message.orbiscraft.ship.travel.permission"));
                                return 0;
                            }
                            boolean stopped = ShipReplicaController.stop(server);
                            context.getSource().sendSuccess(() -> Component.translatable(
                                    stopped
                                            ? "message.orbiscraft.ship.replica.stopped"
                                            : "message.orbiscraft.ship.replica.not_active"), false);
                            return stopped ? 1 : 0;
                        })
                );
    }


    /** Starts the orbital route from a server-validated pilot-seat interaction. */
    public static void launchFromPilotSeat(ServerPlayer player) {
        if (player == null || !(player.level() instanceof ServerLevel sourceLevel)) {
            return;
        }
        if (!sourceLevel.dimension().equals(Level.OVERWORLD)) {
            player.sendSystemMessage(Component.translatable("message.orbiscraft.pilot_seat.launch.not_in_overworld"), true);
            return;
        }
        Entity mount = player.getVehicle();
        if (!PilotSeatController.isPilotSeatMount(mount)) {
            player.sendSystemMessage(Component.translatable("message.orbiscraft.pilot_seat.launch.not_seated"), true);
            return;
        }
        BlockPos seatPos = PilotSeatController.seatBlockPosition(mount);
        BlockPos anchor = ShipBlueprint.resolvePilotSeatAnchor(sourceLevel, seatPos);
        if (anchor == null) {
            player.sendSystemMessage(Component.translatable("message.orbiscraft.pilot_seat.launch.invalid_ship"), true);
            return;
        }
        startOrbitalAscent(player.createCommandSourceStack(), anchor, false);
    }

    /**
     * Starts the orbital route from the Overworld. The ship remains a visual
     * and physical moving replica during the 1,200-tick ascent; its durable
     * structure is transferred directly into OrbisCraft Space at Y=1500.
     */
    private static int startOrbitalAscent(CommandSourceStack source, BlockPos anchor) {
        return startOrbitalAscent(source, anchor, true);
    }

    private static int startOrbitalAscent(
            CommandSourceStack source,
            BlockPos anchor,
            boolean requireOperator
    ) {
        ServerPlayer player = source.getPlayer();
        MinecraftServer server = source.getServer();
        if (player == null || (requireOperator && !isOperator(player, server))) {
            source.sendFailure(Component.translatable("message.orbiscraft.ship.travel.permission"));
            return 0;
        }

        ServerLevel sourceLevel = source.getLevel();
        if (!sourceLevel.dimension().equals(Level.OVERWORLD)) {
            source.sendFailure(Component.translatable(
                    "message.orbiscraft.ship.ascent.space_dimension_required"));
            return 0;
        }

        int ascentHeight = ORBITAL_TARGET_Y - anchor.getY();
        if (ascentHeight <= 0) {
            source.sendFailure(Component.translatable(
                    "message.orbiscraft.ship.ascent.target_already_reached",
                    ORBITAL_TARGET_Y));
            return 0;
        }

        ServerLevel spaceLevel = server.getLevel(ModDimensions.SPACE);
        if (spaceLevel == null) {
            source.sendFailure(Component.translatable(
                    "message.orbiscraft.ship.travel.destination_loading_failed"));
            return 0;
        }

        ShipTravelSavedData travelData = ShipTravelSavedData.get(server);
        if (travelData.isActive()) {
            source.sendFailure(Component.translatable(
                    "message.orbiscraft.ship.travel.already_active"));
            return 0;
        }
        if (travelData.getPendingPlayerTransfers() > 0) {
            source.sendFailure(Component.translatable(
                    "message.orbiscraft.ship.travel.pending_players",
                    travelData.getPendingPlayerTransfers()));
            return 0;
        }

        ShipBlueprint.ReplicaPlan replicaPlan = ShipBlueprint.prepareReplica(sourceLevel, anchor);
        if (!replicaPlan.success()) {
            source.sendFailure(Component.translatable("message.orbiscraft.ship.replica.invalid"));
            return 0;
        }

        ShipBlueprint.LaunchPlan launchPlan = ShipBlueprint.prepareLaunch(sourceLevel, anchor);
        if (!launchPlan.success()) {
            String key = switch (launchPlan.failure()) {
                case NO_ANCHOR -> "message.orbiscraft.ship.launch.no_anchor";
                case NO_PILOT_SEAT -> "message.orbiscraft.ship.launch.no_seat";
                case SOURCE_UNLOADED_CHUNK, UNLOADED_CHUNK ->
                        "message.orbiscraft.ship.launch.unloaded";
                case TOO_LARGE -> "message.orbiscraft.ship.launch.too_large";
                case TOO_MANY_ENTITIES -> "message.orbiscraft.ship.launch.too_many_entities";
                case NO_THRUSTERS -> "message.orbiscraft.ship.launch.no_thrusters";
                default -> "message.orbiscraft.ship.launch.invalid";
            };
            source.sendFailure(Component.translatable(key));
            return 0;
        }

        BlockPos destinationAnchor = new BlockPos(
                anchor.getX(),
                ORBITAL_TARGET_Y,
                anchor.getZ()
        );
        ShipBlueprint.DestinationPlan destinationPlan = ShipBlueprint.prepareDestination(
                sourceLevel,
                anchor,
                spaceLevel,
                destinationAnchor
        );
        if (!destinationPlan.success()) {
            source.sendFailure(travelDestinationFailureMessage(destinationPlan.failure()));
            return 0;
        }

        startOrbitalDestinationPreflight(
                source,
                sourceLevel,
                spaceLevel,
                anchor,
                destinationAnchor,
                destinationPlan,
                replicaPlan,
                launchPlan,
                ascentHeight
        );
        return 1;
    }

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> ascentCommand() {
        return Commands.literal("ascent")
                .then(Commands.literal("orbit")
                        .then(Commands.argument("anchor", BlockPosArgument.blockPos())
                                .executes(context -> startOrbitalAscent(
                                        context.getSource(),
                                        BlockPosArgument.getBlockPos(context, "anchor")
                                ))
                        )
                )
                .then(Commands.literal("start")
                        .then(Commands.argument("anchor", BlockPosArgument.blockPos())
                                .then(Commands.argument("durationTicks", IntegerArgument.integer(20, 2400))
                                        .then(Commands.argument("height", IntegerArgument.integer(16, 256))
                                                .executes(context -> {
                                                    ServerPlayer player = context.getSource().getPlayerOrException();
                                                    MinecraftServer server = context.getSource().getServer();
                                                    if (!isOperator(player, server)) {
                                                        context.getSource().sendFailure(Component.translatable(
                                                                "message.orbiscraft.ship.travel.permission"));
                                                        return 0;
                                                    }

                                                    ServerLevel level = context.getSource().getLevel();
                                                    BlockPos anchor = BlockPosArgument.getBlockPos(context, "anchor");
                                                    int durationTicks = IntegerArgument.getInteger(context, "durationTicks");
                                                    int height = IntegerArgument.getInteger(context, "height");

                                                    ShipBlueprint.ReplicaPlan replicaPlan =
                                                            ShipBlueprint.prepareReplica(level, anchor);
                                                    if (!replicaPlan.success()) {
                                                        context.getSource().sendFailure(Component.translatable(
                                                                "message.orbiscraft.ship.replica.invalid"));
                                                        return 0;
                                                    }

                                                    ShipBlueprint.LaunchPlan launchPlan =
                                                            ShipBlueprint.prepareLaunch(level, anchor);
                                                    if (!launchPlan.success()) {
                                                        String key = switch (launchPlan.failure()) {
                                                            case NO_ANCHOR -> "message.orbiscraft.ship.launch.no_anchor";
                                                            case NO_PILOT_SEAT -> "message.orbiscraft.ship.launch.no_seat";
                                                            case SOURCE_UNLOADED_CHUNK, UNLOADED_CHUNK ->
                                                                    "message.orbiscraft.ship.launch.unloaded";
                                                            case TOO_LARGE -> "message.orbiscraft.ship.launch.too_large";
                                                            case TOO_MANY_ENTITIES ->
                                                                    "message.orbiscraft.ship.launch.too_many_entities";
                                                            case NO_THRUSTERS -> "message.orbiscraft.ship.launch.no_thrusters";
                                                            default -> "message.orbiscraft.ship.launch.invalid";
                                                        };
                                                        context.getSource().sendFailure(Component.translatable(key));
                                                        return 0;
                                                    }

                                                    ShipBlueprint.Failure moveFailure =
                                                            ShipBlueprint.validateVerticalMove(level, anchor, height);
                                                    if (moveFailure != ShipBlueprint.Failure.NONE) {
                                                        String key = switch (moveFailure) {
                                                            case TARGET_OCCUPIED ->
                                                                    "message.orbiscraft.ship.ascent.destination_occupied";
                                                            case TARGET_OUT_OF_BOUNDS, ENTITY_OUT_OF_BOUNDS ->
                                                                    "message.orbiscraft.ship.ascent.destination_out_of_bounds";
                                                            case UNLOADED_CHUNK, SOURCE_UNLOADED_CHUNK ->
                                                                    "message.orbiscraft.ship.ascent.destination_unloaded";
                                                            default -> "message.orbiscraft.ship.ascent.transfer_failed";
                                                        };
                                                        context.getSource().sendFailure(Component.translatable(key));
                                                        return 0;
                                                    }

                                                    int recipients = ShipReplicaController.startAscent(
                                                            level,
                                                            anchor,
                                                            replicaPlan.blocks(),
                                                            replicaPlan.entities(),
                                                            launchPlan.thrusterPositions(),
                                                            durationTicks,
                                                            height,
                                                            replicaPlan.fingerprint()
                                                    );
                                                    if (recipients < 0) {
                                                        context.getSource().sendFailure(Component.translatable(
                                                                "message.orbiscraft.ship.ascent.already_active"));
                                                        return 0;
                                                    }

                                                    context.getSource().sendSuccess(() -> Component.translatable(
                                                            "message.orbiscraft.ship.ascent.started",
                                                            replicaPlan.connectedBlocks(),
                                                            launchPlan.thrusterPositions().size(),
                                                            durationTicks / 20,
                                                            height,
                                                            recipients
                                                    ), false);
                                                    return 1;
                                                })
                                        )
                                )
                        )
                )
                .then(Commands.literal("stop")
                        .executes(context -> {
                            ServerPlayer player = context.getSource().getPlayerOrException();
                            MinecraftServer server = context.getSource().getServer();
                            if (!isOperator(player, server)) {
                                context.getSource().sendFailure(Component.translatable(
                                        "message.orbiscraft.ship.travel.permission"));
                                return 0;
                            }
                            boolean stopped = ShipReplicaController.stop(server);
                            context.getSource().sendSuccess(() -> Component.translatable(
                                    stopped
                                            ? "message.orbiscraft.ship.ascent.stopped"
                                            : "message.orbiscraft.ship.ascent.not_active"), false);
                            return stopped ? 1 : 0;
                        })
                )
                .then(Commands.literal("status")
                        .executes(context -> {
                            ServerPlayer player = context.getSource().getPlayerOrException();
                            MinecraftServer server = context.getSource().getServer();
                            if (!isOperator(player, server)) {
                                context.getSource().sendFailure(Component.translatable(
                                        "message.orbiscraft.ship.travel.permission"));
                                return 0;
                            }

                            ShipAscentSavedData data = ShipAscentSavedData.get(server);
                            if (!data.isActive()) {
                                context.getSource().sendFailure(Component.translatable(
                                        "message.orbiscraft.ship.ascent.not_active"));
                                return 0;
                            }

                            context.getSource().sendSuccess(() -> Component.translatable(
                                    "message.orbiscraft.ship.ascent.status",
                                    data.elapsedTicks() / 20L,
                                    data.durationTicks() / 20L,
                                    data.progressPercent(),
                                    data.sourceDimension(),
                                    data.sourceAnchor().toString()
                            ), false);
                            return 1;
                        })
                );
    }

    private static void startOrbitalDestinationPreflight(
            CommandSourceStack source,
            ServerLevel sourceLevel,
            ServerLevel destinationLevel,
            BlockPos sourceAnchor,
            BlockPos destinationAnchor,
            ShipBlueprint.DestinationPlan plan,
            ShipBlueprint.ReplicaPlan replicaPlan,
            ShipBlueprint.LaunchPlan launchPlan,
            int ascentHeight
    ) {
        MinecraftServer server = source.getServer();
        List<CompletableFuture<?>> loading = new ArrayList<>();
        for (ChunkPos chunkPos : plan.requiredChunks()) {
            loading.add(destinationLevel.getChunkSource().addTicketAndLoadWithRadius(
                    LANDING_PREFLIGHT_TICKET,
                    chunkPos,
                    0
            ));
        }

        source.sendSuccess(
                () -> Component.translatable(
                        "message.orbiscraft.ship.travel.preparing_destination",
                        plan.requiredChunks().size()
                ),
                false
        );

        CompletableFuture.allOf(loading.toArray(CompletableFuture[]::new))
                .whenComplete((ignored, error) -> server.execute(() -> {
                    try {
                        if (error != null) {
                            source.sendFailure(Component.translatable(
                                    "message.orbiscraft.ship.travel.destination_loading_failed"));
                            return;
                        }

                        ShipBlueprint.DestinationCheck destinationCheck =
                                ShipBlueprint.validateDestination(plan, destinationLevel, destinationAnchor);
                        if (!destinationCheck.success()) {
                            source.sendFailure(travelDestinationFailureMessage(destinationCheck.failure()));
                            return;
                        }

                        ShipTravelSavedData travelData = ShipTravelSavedData.get(server);
                        if (travelData.isActive() || travelData.getPendingPlayerTransfers() > 0) {
                            source.sendFailure(Component.translatable(
                                    travelData.getPendingPlayerTransfers() > 0
                                            ? "message.orbiscraft.ship.travel.pending_players"
                                            : "message.orbiscraft.ship.travel.already_active",
                                    travelData.getPendingPlayerTransfers()
                            ));
                            return;
                        }

                        List<ShipPlayerTransfer.Snapshot> initialPassengers =
                                ShipBlueprint.captureAboardPlayers(sourceLevel, sourceAnchor);
                        int recipients = ShipReplicaController.startOrbitalAscent(
                                sourceLevel,
                                sourceAnchor,
                                replicaPlan.blocks(),
                                replicaPlan.entities(),
                                launchPlan.thrusterPositions(),
                                ORBITAL_ASCENT_TICKS,
                                ascentHeight,
                                replicaPlan.fingerprint()
                        );
                        if (recipients < 0) {
                            source.sendFailure(Component.translatable(
                                    "message.orbiscraft.ship.ascent.already_active"));
                            return;
                        }

                        boolean started = travelData.beginOrbitalSimulation(
                                sourceLevel.dimension().identifier().toString(),
                                sourceAnchor,
                                destinationLevel.dimension().identifier().toString(),
                                destinationAnchor,
                                ORBITAL_ASCENT_TICKS,
                                server.overworld().getGameTime(),
                                initialPassengers
                        );
                        if (!started) {
                            ShipReplicaController.stop(server);
                            source.sendFailure(Component.translatable(
                                    travelData.getPendingPlayerTransfers() > 0
                                            ? "message.orbiscraft.ship.travel.pending_players"
                                            : "message.orbiscraft.ship.travel.already_active",
                                    travelData.getPendingPlayerTransfers()
                            ));
                            return;
                        }

                        // Both durable journals are saved before clients receive the first cinematic frame.
                        server.getDataStorage().saveAndJoin();
                        travelData.syncNow(server);
                        source.sendSuccess(
                                () -> Component.translatable(
                                        "message.orbiscraft.ship.ascent.orbital_started",
                                        replicaPlan.connectedBlocks(),
                                        launchPlan.thrusterPositions().size(),
                                        ORBITAL_ASCENT_TICKS / 20,
                                        sourceAnchor.getY(),
                                        ORBITAL_TARGET_Y,
                                        recipients
                                ),
                                false
                        );
                    } catch (RuntimeException exception) {
                        OrbisCraft.LOGGER.error("Could not start the orbital ship handoff", exception);
                        source.sendFailure(Component.translatable(
                                "message.orbiscraft.ship.travel.destination_loading_failed"));
                    } finally {
                        for (ChunkPos chunkPos : plan.requiredChunks()) {
                            destinationLevel.getChunkSource().removeTicketWithRadius(
                                    LANDING_PREFLIGHT_TICKET,
                                    chunkPos,
                                    0
                            );
                        }
                    }
                }));
    }

    private static void startTravelDestinationPreflight(
            CommandSourceStack source,
            ServerLevel destinationLevel,
            BlockPos destinationAnchor,
            ShipBlueprint.DestinationPlan plan,
            String sourceDimension,
            String destinationDimension,
            BlockPos sourceAnchor,
            int durationTicks
    ) {
        MinecraftServer server = source.getServer();
        List<CompletableFuture<?>> loading = new ArrayList<>();
        for (ChunkPos chunkPos : plan.requiredChunks()) {
            loading.add(destinationLevel.getChunkSource().addTicketAndLoadWithRadius(
                    LANDING_PREFLIGHT_TICKET,
                    chunkPos,
                    0
            ));
        }

        source.sendSuccess(
                () -> Component.translatable(
                        "message.orbiscraft.ship.travel.preparing_destination",
                        plan.requiredChunks().size()
                ),
                false
        );

        CompletableFuture.allOf(loading.toArray(CompletableFuture[]::new))
                .whenComplete((ignored, error) -> server.execute(() -> {
                    try {
                        if (error != null) {
                            source.sendFailure(Component.translatable(
                                    "message.orbiscraft.ship.travel.destination_loading_failed"));
                            return;
                        }

                        ShipBlueprint.DestinationCheck destinationCheck =
                                ShipBlueprint.validateDestination(
                                        plan,
                                        destinationLevel,
                                        destinationAnchor
                                );
                        if (!destinationCheck.success()) {
                            source.sendFailure(
                                    travelDestinationFailureMessage(destinationCheck.failure())
                            );
                            return;
                        }

                        ShipTravelSavedData data = ShipTravelSavedData.get(server);
                        boolean started = data.beginSimulation(
                                sourceDimension,
                                sourceAnchor,
                                destinationDimension,
                                destinationAnchor,
                                durationTicks,
                                server.overworld().getGameTime()
                        );
                        if (!started) {
                            source.sendFailure(Component.translatable(
                                    data.getPendingPlayerTransfers() > 0
                                            ? "message.orbiscraft.ship.travel.pending_players"
                                            : "message.orbiscraft.ship.travel.already_active",
                                    data.getPendingPlayerTransfers()
                            ));
                            return;
                        }

                        // Persist before clients start the cinematic and send its initial frame immediately.
                        server.getDataStorage().saveAndJoin();
                        data.syncNow(server);

                        source.sendSuccess(
                                () -> Component.translatable(
                                        "message.orbiscraft.ship.travel.destination_clear",
                                        destinationCheck.checkedBlocks(),
                                        destinationCheck.checkedBlockEntities(),
                                        destinationCheck.checkedEntities()
                                ),
                                false
                        );
                        source.sendSuccess(
                                () -> Component.translatable(
                                        "message.orbiscraft.ship.travel.started",
                                        durationTicks / 20
                                ),
                                false
                        );
                    } catch (RuntimeException exception) {
                        OrbisCraft.LOGGER.error("Could not finish ship landing preflight", exception);
                        source.sendFailure(Component.translatable(
                                "message.orbiscraft.ship.travel.destination_loading_failed"));
                    } finally {
                        // These are temporary loading tickets, not persistent /forceload chunks.
                        for (ChunkPos chunkPos : plan.requiredChunks()) {
                            destinationLevel.getChunkSource().removeTicketWithRadius(
                                    LANDING_PREFLIGHT_TICKET,
                                    chunkPos,
                                    0
                            );
                        }
                    }
                }));
    }

    private static boolean isOperator(ServerPlayer player, MinecraftServer server) {
        return server.getPlayerList().isOp(player.nameAndId());
    }

    private static String formatPos(BlockPos pos) {
        return pos.getX() + ", " + pos.getY() + ", " + pos.getZ();
    }

    private static Component travelDestinationFailureMessage(ShipBlueprint.Failure failure) {
        return Component.translatable(switch (failure) {
            case NO_PILOT_SEAT -> "message.orbiscraft.ship.travel.no_seat";
            case NO_THRUSTERS -> "message.orbiscraft.ship.launch.no_thrusters";
            case NO_ANCHOR -> "message.orbiscraft.ship.travel.no_anchor";
            case UNLOADED_CHUNK -> "message.orbiscraft.ship.travel.destination_unloaded";
            case SOURCE_UNLOADED_CHUNK -> "message.orbiscraft.ship.travel.source_unloaded";
            case DESTINATION_TOO_MANY_CHUNKS -> "message.orbiscraft.ship.travel.destination_too_many_chunks";
            case TOO_LARGE -> "message.orbiscraft.ship.travel.ship_too_large";
            case TOO_MANY_ENTITIES -> "message.orbiscraft.ship.travel.ship_too_many_entities";
            case TARGET_OUT_OF_BOUNDS -> "message.orbiscraft.ship.travel.destination_out_of_bounds";
            case TARGET_OCCUPIED -> "message.orbiscraft.ship.travel.destination_occupied";
            case ENTITY_OUT_OF_BOUNDS -> "message.orbiscraft.ship.travel.destination_entity_out_of_bounds";
            case BLOCK_ENTITY_RESTORE_FAILED -> "message.orbiscraft.ship.travel.preflight_failed";
            case ENTITY_LOAD_FAILED -> "message.orbiscraft.ship.travel.preflight_failed";
            case PLACEMENT_FAILED -> "message.orbiscraft.ship.travel.preflight_failed";
            case NONE -> "message.orbiscraft.ship.travel.preflight_failed";
        });
    }

    private static Component copyFailureMessage(ShipBlueprint.Failure failure) {
        return Component.translatable(switch (failure) {
            case NO_PILOT_SEAT -> "message.orbiscraft.ship.copy.no_seat";
            case NO_THRUSTERS -> "message.orbiscraft.ship.launch.no_thrusters";
            case NO_ANCHOR -> "message.orbiscraft.ship.copy.no_anchor";
            case UNLOADED_CHUNK -> "message.orbiscraft.ship.copy.unloaded";
            case SOURCE_UNLOADED_CHUNK -> "message.orbiscraft.ship.copy.unloaded";
            case DESTINATION_TOO_MANY_CHUNKS -> "message.orbiscraft.ship.copy.too_large";
            case TOO_LARGE -> "message.orbiscraft.ship.copy.too_large";
            case TOO_MANY_ENTITIES -> "message.orbiscraft.ship.copy.too_many_entities";
            case TARGET_OUT_OF_BOUNDS -> "message.orbiscraft.ship.copy.out_of_bounds";
            case TARGET_OCCUPIED -> "message.orbiscraft.ship.copy.target_occupied";
            case ENTITY_OUT_OF_BOUNDS -> "message.orbiscraft.ship.copy.entity_out_of_bounds";
            case BLOCK_ENTITY_RESTORE_FAILED -> "message.orbiscraft.ship.copy.block_entity_failed";
            case ENTITY_LOAD_FAILED -> "message.orbiscraft.ship.copy.entity_failed";
            case PLACEMENT_FAILED -> "message.orbiscraft.ship.copy.placement_failed";
            case NONE -> "message.orbiscraft.ship.copy.placement_failed";
        });
    }
}
