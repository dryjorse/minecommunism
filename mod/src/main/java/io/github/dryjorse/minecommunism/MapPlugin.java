package io.github.dryjorse.minecommunism;

import com.mojang.blaze3d.platform.NativeImage;
import journeymap.api.v2.client.IClientAPI;
import journeymap.api.v2.client.IClientPlugin;
import journeymap.api.v2.client.display.DisplayType;
import journeymap.api.v2.client.display.ImageOverlay;
import journeymap.api.v2.client.display.MarkerOverlay;
import journeymap.api.v2.client.display.PolygonOverlay;
import journeymap.api.v2.client.event.MappingEvent;
import journeymap.api.v2.client.model.MapImage;
import journeymap.api.v2.client.model.MapPolygonWithHoles;
import journeymap.api.v2.client.model.ShapeProperties;
import journeymap.api.v2.client.model.TextProperties;
import journeymap.api.v2.client.util.PolygonHelper;
import journeymap.api.v2.common.Context;
import journeymap.api.v2.common.JourneyMapPlugin;
import journeymap.api.v2.common.event.ClientEventRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/** Draws the colonies on the map of JourneyMap, which finds this class itself; without it nobody loads the class. */
@JourneyMapPlugin(apiVersion = "2.0.0")
public final class MapPlugin implements IClientPlugin {
    private static final String GROUP = "Колонии";
    private IClientAPI map;
    /** the world on the map, null while there is none */
    private ResourceKey<Level> world;

    @Override public String getModId() { return MineCommunism.ID; }

    @Override public void initialize(IClientAPI api) {
        map = api;
        MapBorders.onChange = this::draw;
        ClientEventRegistry.MAPPING_EVENT.subscribe(MineCommunism.ID, (MappingEvent e) -> {
            ResourceKey<Level> w = e.getStage() == MappingEvent.Stage.MAPPING_STARTED ? e.dimension : null;
            Minecraft.getInstance().execute(() -> { world = w; draw(); });
        });
    }

    private void draw() {
        map.removeAll(MineCommunism.ID);
        if (world == null || !MapBorders.told()) return;
        map.removeAll("minecolonies", DisplayType.Polygon); // what it has drawn so far
        for (MapBorders.Land l : MapBorders.all) if (l.world().equals(world.location().toString())) try { draw(l); }
        catch (Exception e) { MineCommunism.LOG.error("Cannot draw {} on the map", l.name(), e); }
    }

    private void draw(MapBorders.Land l) throws Exception {
        if (MineCommunism.MAP_FLAGS.get()) { spread(l); return; }
        ShapeProperties shape = new ShapeProperties().setStrokeColor(l.colour()).setStrokeOpacity(1).setStrokeWidth(3).setStrokePosition(ShapeProperties.StrokePosition.INSIDE)
                .setFillColor(l.colour()).setFillOpacity(0.12f);
        for (MapPolygonWithHoles p : PolygonHelper.createChunksPolygon(l.chunks(), l.mid().getY())) {
            PolygonOverlay o = new PolygonOverlay(MineCommunism.ID, world, shape, p);
            o.setOverlayGroupName(GROUP);
            map.show(o);
        }
        flag(l, Context.UI.Fullscreen, 1);
        flag(l, Context.UI.Minimap, 0.5f);
    }
    /** The flag all over the land, like countries on a map of the world, and the name above it, not to cover the drawing. */
    private void spread(MapBorders.Land l) throws Exception {
        MapBorders.Box b = MapBorders.box(l.chunks());
        MapArt.Picture cloth = MapBorders.cloth(l, b);
        int y = l.mid().getY();
        BlockPos from = new BlockPos(b.x() * 16, y, b.z() * 16), to = from.offset(b.w() * 16, 0, b.h() * 16);
        spread(from, to, MapBorders.image(cloth, 0.9f), Context.UI.Fullscreen);
        spread(from, to, MapBorders.image(cloth, 0.4f), Context.UI.Minimap); // one has to find the way at home
        int[] top = l.chunks().stream().filter(c -> c.z == b.z()).mapToInt(c -> c.x).sorted().toArray();
        MarkerOverlay o = new MarkerOverlay(MineCommunism.ID, new BlockPos((top[0] + top[top.length - 1] + 1) * 8, y, b.z() * 16),
                new MapImage(new NativeImage(1, 1, true)).setDisplayWidth(1).setDisplayHeight(1).centerAnchors());
        o.setDimension(world).setOverlayGroupName(GROUP).setLabel(l.name()).setDisplayOrder(1000).setTextProperties(name().setOffsetY(4));
        map.show(o);
    }
    private void spread(BlockPos from, BlockPos to, NativeImage picture, Context.UI where) throws Exception {
        ImageOverlay o = new ImageOverlay(MineCommunism.ID, from, to, new MapImage(picture).setBlur(true));
        o.setDimension(world).setOverlayGroupName(GROUP).setDisplayOrder(-1000).setActiveUIs(where);
        map.show(o);
    }
    private static TextProperties name() { return new TextProperties().setColor(0xFFFFFF).setBackgroundColor(0).setBackgroundOpacity(0.6f).setFontShadow(true); }
    private void flag(MapBorders.Land l, Context.UI where, float size) throws Exception {
        double w = MapBorders.WIDE * size, h = MapBorders.HIGH * size;
        MarkerOverlay o = new MarkerOverlay(MineCommunism.ID, l.mid(), new MapImage(MapBorders.picture(l.flag())).setDisplayWidth(w).setDisplayHeight(h).centerAnchors().setBlur(false));
        o.setDimension(world).setOverlayGroupName(GROUP).setLabel(l.name()).setDisplayOrder(1000).setActiveUIs(where)
                .setTextProperties(name().setOffsetY((int) (h / 2) + 4));
        map.show(o);
    }
}
