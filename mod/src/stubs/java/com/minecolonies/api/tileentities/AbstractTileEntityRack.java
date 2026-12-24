package com.minecolonies.api.tileentities;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.items.IItemHandlerModifiable;

public abstract class AbstractTileEntityRack extends BlockEntity {
    protected AbstractTileEntityRack(BlockEntityType<?> type, BlockPos pos, BlockState state) { super(type, pos, state); }
    public IItemHandlerModifiable getInventory() { throw new AssertionError(); }
}
