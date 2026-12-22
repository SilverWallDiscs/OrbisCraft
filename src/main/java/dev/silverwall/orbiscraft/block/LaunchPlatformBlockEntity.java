package dev.silverwall.orbiscraft.block;

import dev.silverwall.orbiscraft.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/**
 * Ship anchor marker. Its perimeter turns red when the connected 3D structure
 * exceeds the ship limit and is therefore considered connected to the world.
 */
public final class LaunchPlatformBlockEntity extends BlockEntity {
    private boolean connectedToWorld;

    public LaunchPlatformBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.LAUNCH_PLATFORM, pos, state);
    }

    public boolean isConnectedToWorld() {
        return connectedToWorld;
    }

    public void setConnectedToWorld(boolean connectedToWorld) {
        if (this.connectedToWorld == connectedToWorld) {
            return;
        }

        this.connectedToWorld = connectedToWorld;
        setChanged();
    }

    @Override
    public void setChanged() {
        super.setChanged();

        if (level != null && !level.isClientSide()) {
            BlockState state = getBlockState();
            level.sendBlockUpdated(worldPosition, state, state, Block.UPDATE_ALL);
        }
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.putBoolean("connected_to_world", connectedToWorld);
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        connectedToWorld = input.getBooleanOr("connected_to_world", false);
    }

    @Override
    public CompoundTag getUpdateTag(HolderGetter.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
