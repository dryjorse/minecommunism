package com.minecolonies.api.colony.permissions;

public interface IPermissions {
    String getOwnerName();
    Rank getRankNeutral();
    boolean hasPermission(net.minecraft.world.entity.player.Player player, Action action);
}
