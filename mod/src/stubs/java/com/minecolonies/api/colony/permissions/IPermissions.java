package com.minecolonies.api.colony.permissions;

import java.util.Map;
import java.util.UUID;

public interface IPermissions {
    String getOwnerName();
    Rank getRankNeutral();
    Map<UUID, ColonyPlayer> getPlayers();
}
