package journeymap.api.v2.client;

import journeymap.api.v2.client.display.*;
import journeymap.api.v2.common.CommonAPI;

public interface IClientAPI extends CommonAPI { void show(Displayable d) throws Exception; void removeAll(String modId, DisplayType type); void removeAll(String modId); }
