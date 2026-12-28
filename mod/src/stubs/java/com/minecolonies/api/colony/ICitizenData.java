package com.minecolonies.api.colony;

import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import net.minecraft.core.BlockPos;

import java.util.Optional;

public interface ICitizenData extends ICivilianData {
    Optional<AbstractEntityCitizen> getEntity();
    BlockPos getLastPosition();
}
