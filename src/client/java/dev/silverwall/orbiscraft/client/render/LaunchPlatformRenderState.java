package dev.silverwall.orbiscraft.client.render;

import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;

/**
 * Per-frame outline segments for one tile of the connected launch-platform area.
 */
public final class LaunchPlatformRenderState extends BlockEntityRenderState {
    public boolean northEdge;
    public boolean eastEdge;
    public boolean southEdge;
    public boolean westEdge;
}
