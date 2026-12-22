package com.minecolonies.api.colony;

import net.minecraft.world.level.Level;

import java.util.List;

/** Only the signatures of MineColonies this mod calls, to compile against. Never packed: the real mod answers in the game. */
public interface IColonyManager {
    static IColonyManager getInstance() { throw new AssertionError(); }
    List<IColonyView> getColonyViews(Level level);
}
