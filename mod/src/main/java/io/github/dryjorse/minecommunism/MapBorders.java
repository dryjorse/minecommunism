package io.github.dryjorse.minecommunism;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.List;

/** All colonies as the server knows them, for the map: their whole land, explored or not. Knows nothing of JourneyMap: {@link MapPlugin} draws. */
public final class MapBorders {
    private MapBorders() {}

    record Land(String world, String name, BlockPos mid, int colour, Flag flag, List<ChunkPos> chunks) {}

    /** set by the plugin when JourneyMap is there */
    static Runnable onChange;
    static List<Land> all = List.of();
    private static boolean told;
    private static int visit;

    /** The server has told about the colonies, so MineColonies does not have to guess from the chunks nearby. */
    public static boolean told() { return told; }

    /** how many colonies are known, for the tests */
    public static String count() { return told + " " + all.stream().map(l -> l.name() + " " + l.chunks().size()).toList(); }

    static void forget() { visit++; all = List.of(); told = false; if (onChange != null) onChange.run(); }
    /** Asks the server; from then on it also tells about every change. An older server refuses, and all stays as it was. */
    static void fetch() {
        if (onChange == null || !Api.present()) return;
        int at = visit;
        Api.ask("GET", "/api/map", null).thenAccept(o -> Minecraft.getInstance().execute(() -> { if (at == visit) accept(o); }));
    }
    static void accept(JsonObject o) {
        List<Land> next = new ArrayList<>();
        for (JsonElement x : o.getAsJsonArray("colonies")) next.add(land(x.getAsJsonObject()));
        all = next; told = true;
        if (onChange != null) onChange.run();
    }

    private static Land land(JsonObject o) {
        List<ChunkPos> chunks = new ArrayList<>();
        JsonArray rows = o.getAsJsonArray("land");
        for (int i = 0; i + 2 < rows.size(); i += 3) for (int n = 0; n < rows.get(i + 2).getAsInt(); n++) chunks.add(new ChunkPos(rows.get(i + 1).getAsInt() + n, rows.get(i).getAsInt()));
        Flag flag = o.has("draw") ? Flag.of(o.get("draw").getAsString()) : null;
        if (flag == null) flag = Flag.ofTownHall(o.getAsJsonArray("flag"));
        int team = o.has("colour") ? o.get("colour").getAsInt() : 0xFFFFFF, colour = colour(o.get("id").getAsInt(), team, flag.ground);
        // nobody has chosen a flag yet: a white cloth looks like a hole in the map
        if (dull(flag.ground) && flag.same(Flag.empty(flag.ground))) flag = Flag.empty(colour);
        return new Land(o.get("world").getAsString(), o.get("name").getAsString(), new BlockPos(o.get("x").getAsInt(), o.get("y").getAsInt(), o.get("z").getAsInt()),
                colour, flag, chunks);
    }

    /** The colour chosen in the town hall. White is what everybody starts with, and black is not seen on the map: then the cloth of the flag, then one by the number. */
    private static int colour(int id, int team, int cloth) {
        int c = !dull(team) ? team : !dull(cloth) ? cloth : Mth.hsvToRgb(id * 0.381966f % 1, 0.75f, 1) & 0xFFFFFF;
        int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255, top = Math.max(r, Math.max(g, b));
        if (top >= 215) return c; // a dark one is lost on the map
        float k = 215f / top;
        return Math.round(r * k) << 16 | Math.round(g * k) << 8 | Math.round(b * k);
    }
    private static boolean dull(int c) { int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255; return Math.min(r, Math.min(g, b)) > 225 || Math.max(r, Math.max(g, b)) < 60; }

    static final int EDGE = 2, WIDE = Flag.W + 2 * EDGE, HIGH = Flag.H + 2 * EDGE;
    /** The flag with an edge that is seen on any ground. A new picture every time: the map keeps it. */
    static NativeImage picture(Flag f) {
        NativeImage img = new NativeImage(WIDE, HIGH, true);
        for (int y = 0; y < HIGH; y++) for (int x = 0; x < WIDE; x++) {
            int e = Math.min(Math.min(x, y), Math.min(WIDE - 1 - x, HIGH - 1 - y)), c;
            if (e == 0) c = 0x15110D; else if (e < EDGE) c = 0xF2E3B8;
            else c = dot(f, x - EDGE, y - EDGE);
            img.setPixelRGBA(x, y, solid(c));
        }
        return img;
    }
    private static int dot(Flag f, int x, int y) { int c = f.dots[y * Flag.W + x]; return c == Flag.NONE ? f.ground : c; }
    private static int solid(int c) { return 0xFF000000 | (c & 255) << 16 | c & 0xFF00 | c >> 16 & 255; }

    /** what the land fits into, in chunks */
    record Box(int x, int z, int w, int h) {}
    static Box box(List<ChunkPos> land) {
        int x = land.stream().mapToInt(c -> c.x).min().orElse(0), z = land.stream().mapToInt(c -> c.z).min().orElse(0);
        return new Box(x, z, land.stream().mapToInt(c -> c.x).max().orElse(0) - x + 1, land.stream().mapToInt(c -> c.z).max().orElse(0) - z + 1);
    }
    static MapArt.Picture cloth(Land l, Box b) {
        boolean[][] land = new boolean[b.h][b.w];
        for (ChunkPos c : l.chunks) land[c.z - b.z][c.x - b.x] = true;
        int[] dots = new int[Flag.W * Flag.H];
        for (int i = 0; i < dots.length; i++) dots[i] = dot(l.flag, i % Flag.W, i / Flag.W);
        return MapArt.paint(land, dots, Flag.W, Flag.H, l.colour);
    }
    /** For the map: the trim is solid, the cloth lets the ground through as much as asked. */
    static NativeImage image(MapArt.Picture p, float opacity) {
        NativeImage img = new NativeImage(p.w(), p.h(), true);
        int alpha = Math.round(opacity * 255) << 24;
        for (int i = 0; i < p.dots().length; i++) if (p.dots()[i] != 0) img.setPixelRGBA(i % p.w(), i / p.w(), solid(p.dots()[i]) & 0xFFFFFF | (p.trim()[i] ? 0xFF000000 : alpha));
        return img;
    }
}
