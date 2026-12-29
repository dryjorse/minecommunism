package journeymap.api.v2.client.model;

import com.mojang.blaze3d.platform.NativeImage;

public final class MapImage {
    public MapImage(NativeImage i) {}
    public MapImage setDisplayWidth(double w) { return this; }
    public MapImage setDisplayHeight(double h) { return this; }
    public MapImage setOpacity(float o) { return this; }
    public MapImage setBlur(boolean b) { return this; }
    public MapImage centerAnchors() { return this; }
}
