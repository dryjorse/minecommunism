package com.minecolonies.api.colony.buildings.modules;

public interface IBuildingModule { default void markDirty() { throw new AssertionError(); } }
