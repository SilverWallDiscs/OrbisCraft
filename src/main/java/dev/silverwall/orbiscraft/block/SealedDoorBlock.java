package dev.silverwall.orbiscraft.block;

import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.properties.BlockSetType;

/**
 * A normal two-block-tall, hand-operated door that seals oxygen rooms while closed.
 * The room scanner treats its closed state as an airtight wall and its open state
 * as an opening into the connected space.
 */
public final class SealedDoorBlock extends DoorBlock {
    public SealedDoorBlock(BlockBehaviour.Properties properties) {
        super(BlockSetType.COPPER, properties);
    }
}
