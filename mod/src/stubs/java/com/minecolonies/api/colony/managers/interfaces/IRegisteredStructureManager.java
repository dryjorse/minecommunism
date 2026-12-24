package com.minecolonies.api.colony.managers.interfaces;

import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.buildings.workerbuildings.ITownHall;
import com.minecolonies.api.colony.buildings.workerbuildings.IWareHouse;

import java.util.List;

public interface IRegisteredStructureManager extends ICommonRegisteredStructureManager<IBuilding, ITownHall> { List<IWareHouse> getWareHouses(); }
