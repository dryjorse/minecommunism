package com.minecolonies.api.colony;

import com.minecolonies.api.colony.permissions.ColonyPlayer;
import com.minecolonies.api.colony.permissions.IPermissions;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import java.util.Map;
import java.util.UUID;

public interface IColonyView {
    int getID();
    String getName();
    ResourceKey<Level> getDimension();
    Map<UUID, ColonyPlayer> getPlayers();
    IPermissions getPermissions();
}
