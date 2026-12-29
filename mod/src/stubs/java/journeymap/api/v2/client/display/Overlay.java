package journeymap.api.v2.client.display;

import journeymap.api.v2.client.model.TextProperties;
import journeymap.api.v2.common.Context;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

public abstract class Overlay extends Displayable {
    public Overlay setDimension(ResourceKey<Level> d) { return this; }
    public Overlay setOverlayGroupName(String s) { return this; }
    public Overlay setTitle(String s) { return this; }
    public Overlay setLabel(String s) { return this; }
    public Overlay setDisplayOrder(int n) { return this; }
    public Overlay setTextProperties(TextProperties t) { return this; }
    public Overlay setActiveUIs(Context.UI... u) { return this; }
}
