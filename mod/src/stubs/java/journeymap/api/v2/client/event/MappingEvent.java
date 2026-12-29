package journeymap.api.v2.client.event;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

public class MappingEvent extends ClientEvent {
    public enum Stage { MAPPING_STARTED, MAPPING_STOPPED }
    public Stage getStage() { return null; }
}
