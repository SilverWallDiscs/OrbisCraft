package dev.silverwall.orbiscraft.client.render;

import net.minecraft.core.BlockPos;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;

/**
 * Per-frame outline segments and connection warning color for the ship anchor.
 */
public final class LaunchPlatformRenderState extends BlockEntityRenderState {
    public boolean northEdge;
    public boolean eastEdge;
    public boolean southEdge;
    public boolean westEdge;
    public int borderColor;
    public BlockPos anchorPos = BlockPos.ZERO;
    public String dimension = "";
}
