package com.minecolonies.api.crafting;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;

import java.util.List;

public interface IRecipeStorage {
    ItemStack getPrimaryOutput();
    List<ItemStack> getAlternateOutputs();
    List<ItemStorage> getCleanedInput();
    Block getIntermediate();
}
