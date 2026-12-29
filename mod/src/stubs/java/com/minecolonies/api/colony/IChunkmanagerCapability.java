package com.minecolonies.api.colony;

import com.minecolonies.api.util.ChunkLoadStorage;
import net.minecraft.world.level.ChunkPos;

import java.util.Map;

public interface IChunkmanagerCapability { Map<ChunkPos, ChunkLoadStorage> getAllChunkStorages(); }
