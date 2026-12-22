package dev.silverwall.orbiscraft.client.render;

import java.util.List;

import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.core.BlockPos;

/**
 * Immutable frame data for the oxygenator room bubble.
 */
public final class OxygenatorRenderState extends BlockEntityRenderState {
    public List<BlockPos> roomCells = List.of();
    public int fillPercentage;
    public boolean roomSealed;
    public boolean canProduceOxygen;
    public String label = "";
}
