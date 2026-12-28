package com.minecolonies.api.entity.citizen;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.level.Level;

public abstract class AbstractEntityCitizen extends PathfinderMob { protected AbstractEntityCitizen(EntityType<? extends PathfinderMob> t, Level w) { super(t, w); } }
