package com.minecolonies.core;

import com.minecolonies.api.colony.IChunkmanagerCapability;
import com.minecolonies.api.configuration.Configuration;
import net.minecraftforge.common.capabilities.Capability;

public class MineColonies {
    public static final Capability<IChunkmanagerCapability> CHUNK_STORAGE_UPDATE_CAP = stub();
    public static Configuration getConfig() { return null; }
    private static <T> T stub() { return null; }
}
