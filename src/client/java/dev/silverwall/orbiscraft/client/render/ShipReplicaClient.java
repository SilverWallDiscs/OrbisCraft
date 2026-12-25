package dev.silverwall.orbiscraft.client.render;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.silverwall.orbiscraft.block.LaunchPlatformBlockEntity;
import dev.silverwall.orbiscraft.block.ShipCollisionManager;
import dev.silverwall.orbiscraft.client.physics.ShipPlayerCollider;
import dev.silverwall.orbiscraft.network.ShipReplicaPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.BlockAttachedEntity;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Submits the visual-only replica of a ship.
 *
 * Ordinary block models, block-entity renderers, and tracked entities share
 * one smooth group transform. During ascent, source geometry is hidden so the
 * viewer sees one ship rising rather than a second ship being teleported.
 */
public final class ShipReplicaClient {
    private static final ReplicaIndex EMPTY = new ReplicaIndex(null, Set.of(), Set.of());
    private static volatile ReplicaIndex ACTIVE = EMPTY;

    private ShipReplicaClient() {
    }

    public static void register() {
        // Submit the replica once per level render, independent of the original
        // launch-platform chunk. The player may leave that chunk far behind or
        // the client may unload it while the payload remains active.
        LevelRenderEvents.COLLECT_SUBMITS.register(context -> {
            ReplicaIndex index = ACTIVE;
            ShipReplicaPayload payload = index.payload();
            if (payload == null || !payload.active() || !payload.ascentActive()) {
                return;
            }
            submit(
                    payload.anchor(),
                    payload.dimension(),
                    context.poseStack(),
                    context.submitNodeCollector(),
                    context.levelState().cameraRenderState
            );
        });

        // Capture the local player's start-of-tick position, then resolve
        // swept collisions after vanilla physics (Create's post-tick pattern).
        ClientTickEvents.START_CLIENT_TICK.register(client -> {
            if (client.player != null && client.level != null && !client.isPaused()) {
                ShipPlayerCollider.beginTick(client.player, client.level, ACTIVE.payload());
            }
        });
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.player != null && client.level != null && !client.isPaused()) {
                ShipCollisionManager.advanceClientClock(client.level);
                ShipPlayerCollider.tick(client.player, client.level, ACTIVE.payload());
                ShipEntityCarrier.tick(client.player, client.level, ACTIVE.payload());
            }
        });
        ClientPlayNetworking.registerGlobalReceiver(ShipReplicaPayload.TYPE, (payload, context) ->
                Minecraft.getInstance().execute(() -> applyReplica(Minecraft.getInstance(), payload))
        );
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) ->
                applyReplica(client, null)
        );
    }

    private static void applyReplica(Minecraft minecraft, ShipReplicaPayload payload) {
        ReplicaIndex previous = ACTIVE;
        ReplicaIndex next = payload == null || !payload.active() ? EMPTY : createIndex(payload);
        ACTIVE = next;
        ShipCollisionManager.setClientPayload(next.payload());
        ShipPlayerCollider.reset();
        ShipEntityCarrier.reset();
        refreshSourceSections(minecraft, previous, next);
    }

    private static ReplicaIndex createIndex(ShipReplicaPayload payload) {
        Set<Long> blocks = new HashSet<>();
        for (ShipReplicaPayload.BlockEntry block : payload.blocks()) {
            blocks.add(payload.anchor().offset(block.relativePos()).asLong());
        }
        return new ReplicaIndex(payload, Set.copyOf(blocks), Set.copyOf(payload.entities()));
    }

    private static void refreshSourceSections(
            Minecraft minecraft,
            ReplicaIndex previous,
            ReplicaIndex next
    ) {
        ClientLevel level = minecraft.level;
        if (level == null) {
            return;
        }

        String currentDimension = level.dimension().identifier().toString();
        Set<SectionCoordinate> sections = new HashSet<>();
        collectSections(previous, currentDimension, sections);
        collectSections(next, currentDimension, sections);
        for (SectionCoordinate section : sections) {
            level.setSectionDirtyWithNeighbors(section.x(), section.y(), section.z());
        }
    }

    private static void collectSections(
            ReplicaIndex index,
            String currentDimension,
            Set<SectionCoordinate> output
    ) {
        ShipReplicaPayload payload = index.payload();
        if (payload == null || !payload.dimension().equals(currentDimension)) {
            return;
        }
        for (ShipReplicaPayload.BlockEntry block : payload.blocks()) {
            BlockPos pos = payload.anchor().offset(block.relativePos());
            output.add(new SectionCoordinate(pos.getX() >> 4, pos.getY() >> 4, pos.getZ() >> 4));
        }
    }

    public static boolean shouldHideSourceBlock(BlockPos pos) {
        ReplicaIndex index = ACTIVE;
        return isAscentInCurrentDimension(index) && index.blockPositions().contains(pos.asLong());
    }

    public static boolean shouldHideSourceBlockEntity(BlockEntity blockEntity) {
        return !(blockEntity instanceof LaunchPlatformBlockEntity)
                && shouldHideSourceBlock(blockEntity.getBlockPos());
    }

    public static boolean shouldHideSourceEntity(Entity entity) {
        ReplicaIndex index = ACTIVE;
        return entity instanceof BlockAttachedEntity
                && isAscentInCurrentDimension(index)
                && index.entityIds().contains(entity.getUUID());
    }

    private static boolean isAscentInCurrentDimension(ReplicaIndex index) {
        ShipReplicaPayload payload = index.payload();
        if (payload == null || !payload.ascentActive()) {
            return false;
        }
        ClientLevel level = Minecraft.getInstance().level;
        return level != null && payload.dimension().equals(level.dimension().identifier().toString());
    }

    public static void submit(
            BlockPos anchor,
            String dimension,
            PoseStack poseStack,
            SubmitNodeCollector collector,
            CameraRenderState camera
    ) {
        ReplicaIndex index = ACTIVE;
        ShipReplicaPayload replica = index.payload();
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (replica == null
                || level == null
                || !replica.dimension().equals(dimension)
                || !replica.dimension().equals(level.dimension().identifier().toString())
                || !replica.anchor().equals(anchor)
                || replica.blocks().isEmpty()) {
            return;
        }

        double replicaLift;
        if (replica.ascentActive()) {
            float partialTick = minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(false);
            // Same two samples the player is interpolated between.
            replicaLift = ShipCollisionManager.renderLift(partialTick);
        } else {
            int minY = Integer.MAX_VALUE;
            int maxY = Integer.MIN_VALUE;
            for (ShipReplicaPayload.BlockEntry block : replica.blocks()) {
                minY = Math.min(minY, block.relativePos().getY());
                maxY = Math.max(maxY, block.relativePos().getY());
            }
            replicaLift = maxY - minY + 2.0;
        }

        if (camera == null || camera.pos == null) {
            return;
        }

        poseStack.pushPose();

        // COLLECT_SUBMITS exposes a fresh world-level PoseStack, unlike a
        // BlockEntityRenderer's stack which is already translated to its
        // block position relative to the camera. Match vanilla/Create's
        // render-origin convention before applying the ship-local transform.
        poseStack.translate(
                anchor.getX() - camera.pos.x,
                anchor.getY() - camera.pos.y,
                anchor.getZ() - camera.pos.z
        );
        poseStack.translate(0.0, replicaLift, 0.0);

        // Submit ordinary baked block models.
        for (ShipReplicaPayload.BlockEntry block : replica.blocks()) {
            var model = minecraft.getModelManager()
                    .getBlockStateModelSet()
                    .get(block.state());
            List<BlockStateModelPart> parts = new ArrayList<>();
            model.collectParts(RandomSource.create(), parts);
            if (parts.isEmpty()) {
                continue;
            }

            // Grass, leaves, etc. are grayscale textures tinted by their biome.
            var tintSources = minecraft.getBlockColors().getTintSources(block.state());
            BlockPos tintPos = replica.anchor().offset(block.relativePos());
            int[] tints = new int[Math.max(1, tintSources.size())];
            tints[0] = -1;
            for (int layer = 0; layer < tintSources.size(); layer++) {
                tints[layer] = 0xFF000000
                        | tintSources.get(layer).colorInWorld(block.state(), level, tintPos);
            }

            poseStack.pushPose();
            poseStack.translate(
                    block.relativePos().getX(),
                    block.relativePos().getY(),
                    block.relativePos().getZ()
            );
            submitBlockModelByMaterialLayer(poseStack, collector, parts, tints);
            poseStack.popPose();
        }

        // Reuse source block entities' render states at the moving replica positions.
        var blockEntityDispatcher = minecraft.getBlockEntityRenderDispatcher();
        for (ShipReplicaPayload.BlockEntry block : replica.blocks()) {
            BlockPos sourcePos = replica.anchor().offset(block.relativePos());
            BlockEntity sourceBlockEntity = level.getBlockEntity(sourcePos);
            if (sourceBlockEntity == null || sourceBlockEntity.isRemoved()
                    || sourceBlockEntity instanceof LaunchPlatformBlockEntity) {
                continue;
            }

            var blockEntityRenderer = blockEntityDispatcher.getRenderer(sourceBlockEntity);
            if (blockEntityRenderer == null) {
                continue;
            }

            boolean globallyRendered = blockEntityRenderer.shouldRenderOffScreen();
            BlockEntityRenderState renderState = blockEntityDispatcher.tryExtractRenderState(
                    sourceBlockEntity,
                    0.0F,
                    null,
                    globallyRendered
            );
            if (renderState == null) {
                continue;
            }

            poseStack.pushPose();
            poseStack.translate(
                    block.relativePos().getX(),
                    block.relativePos().getY(),
                    block.relativePos().getZ()
            );
            blockEntityDispatcher.submit(renderState, poseStack, collector, camera);
            poseStack.popPose();
        }

        // Item frames and paintings stay at the source; draw them riding with the ship.
        var entityDispatcher = minecraft.getEntityRenderDispatcher();
        for (UUID entityId : replica.entities()) {
            Entity sourceEntity = level.getEntity(entityId);
            if (!(sourceEntity instanceof BlockAttachedEntity) || sourceEntity.isRemoved()) {
                continue;
            }
            entityDispatcher.submit(
                    entityDispatcher.extractEntity(sourceEntity, 0.0F),
                    camera,
                    sourceEntity.getX() - anchor.getX(),
                    sourceEntity.getY() - anchor.getY(),
                    sourceEntity.getZ() - anchor.getZ(),
                    poseStack,
                    collector
            );
        }

        poseStack.popPose();
    }

    /**
     * Preserve the material layer baked into every model quad. A single
     * solid-moving-block submission makes glass and crystal faces opaque;
     * submit each quad through the matching moving-block layer instead.
     */
    private static void submitBlockModelByMaterialLayer(
            PoseStack poseStack,
            SubmitNodeCollector collector,
            List<BlockStateModelPart> parts,
            int[] tints
    ) {
        for (ChunkSectionLayer layer : ChunkSectionLayer.values()) {
            List<BlockStateModelPart> layerParts = new ArrayList<>();
            for (BlockStateModelPart part : parts) {
                LayerFilteredBlockStateModelPart filtered =
                        new LayerFilteredBlockStateModelPart(part, layer);
                if (filtered.hasQuads()) {
                    layerParts.add(filtered);
                }
            }
            if (layerParts.isEmpty()) {
                continue;
            }

            switch (layer) {
                case SOLID -> collector.submitBlockModel(
                        poseStack, RenderTypes.solidMovingBlock(), layerParts,
                        tints, 0x00F000F0, 0, 0
                );
                case CUTOUT -> collector.submitBlockModel(
                        poseStack, RenderTypes.cutoutMovingBlock(), layerParts,
                        tints, 0x00F000F0, 0, 0
                );
                case TRANSLUCENT -> collector.submitBlockModel(
                        poseStack, RenderTypes.translucentMovingBlock(), layerParts,
                        tints, 0x00F000F0, 0, 0
                );
            }
        }
    }

    /**
     * A read-only view of one baked model part containing only quads assigned
     * to a specific chunk render layer. The original AO and particle material
     * stay intact, while material flags are recomputed from the filtered quads.
     */
    private record LayerFilteredBlockStateModelPart(
            BlockStateModelPart delegate,
            ChunkSectionLayer layer
    ) implements BlockStateModelPart {
        @Override
        public List<BakedQuad> getQuads(net.minecraft.core.Direction direction) {
            return delegate.getQuads(direction).stream()
                    .filter(quad -> quad.materialInfo().layer() == layer)
                    .toList();
        }

        @Override
        public boolean useAmbientOcclusion() {
            return delegate.useAmbientOcclusion();
        }

        @Override
        public Material.Baked particleMaterial() {
            return delegate.particleMaterial();
        }

        @Override
        public int materialFlags() {
            int flags = 0;
            for (BakedQuad quad : getQuads(null)) {
                flags |= quad.materialInfo().flags();
            }
            for (net.minecraft.core.Direction direction : net.minecraft.core.Direction.values()) {
                for (BakedQuad quad : getQuads(direction)) {
                    flags |= quad.materialInfo().flags();
                }
            }
            return flags;
        }

        private boolean hasQuads() {
            if (!getQuads(null).isEmpty()) {
                return true;
            }
            for (net.minecraft.core.Direction direction : net.minecraft.core.Direction.values()) {
                if (!getQuads(direction).isEmpty()) {
                    return true;
                }
            }
            return false;
        }
    }

    private record ReplicaIndex(
            ShipReplicaPayload payload,
            Set<Long> blockPositions,
            Set<UUID> entityIds
    ) {
    }

    private record SectionCoordinate(int x, int y, int z) {
    }
}
