package io.github.dryjorse.minecommunism;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.entity.BannerPattern;

import java.io.IOException;
import java.util.Arrays;
import java.util.Base64;

/** A flag drawn dot by dot: the colour of the cloak and W × H dots, NONE where the cloak itself is seen. It goes to the server as three bytes for the cloak and for every dot. */
final class Flag {
    static final int W = 20, H = 40, NONE = -1;

    final int ground;
    final int[] dots;
    Flag(int ground, int[] dots) { this.ground = ground; this.dots = dots; }

    static Flag empty(int ground) { int[] d = new int[W * H]; Arrays.fill(d, NONE); return new Flag(ground, d); }
    boolean same(Flag o) { return o != null && ground == o.ground && Arrays.equals(dots, o.dots); }

    String text() {
        byte[] b = new byte[3 + dots.length * 3];
        put(b, 0, ground);
        for (int i = 0; i < dots.length; i++) put(b, 3 + i * 3, dots[i] == NONE ? ground : dots[i]);
        return Base64.getEncoder().encodeToString(b);
    }
    private static void put(byte[] b, int at, int c) { b[at] = (byte) (c >> 16); b[at + 1] = (byte) (c >> 8); b[at + 2] = (byte) c; }

    /** null when it is no flag */
    static Flag of(String text) {
        byte[] b;
        try { b = Base64.getDecoder().decode(text); } catch (IllegalArgumentException e) { return null; }
        if (b.length != 3 + W * H * 3) return null;
        int[] c = new int[1 + W * H];
        for (int i = 0; i < c.length; i++) c[i] = (b[i * 3] & 255) << 16 | (b[i * 3 + 1] & 255) << 8 | b[i * 3 + 2] & 255;
        int[] dots = Arrays.copyOfRange(c, 1, c.length);
        for (int i = 0; i < dots.length; i++) if (dots[i] == c[0]) dots[i] = NONE;
        return new Flag(c[0], dots);
    }

    /** The flag from the town hall, [[pattern, colour], …], as dots to go on from. */
    static Flag ofTownHall(JsonArray layers) {
        int ground = 0xF9FFFE;
        int[] now = null;
        if (layers != null) for (JsonElement x : layers) {
            int dye = dye(DyeColor.byId(x.getAsJsonArray().get(1).getAsInt()));
            if (now == null) { ground = dye; now = new int[W * H]; Arrays.fill(now, NONE); continue; }
            Holder<BannerPattern> p = BannerPattern.byHash(x.getAsJsonArray().get(0).getAsString());
            if (p == null || p.unwrapKey().isEmpty()) continue;
            ResourceLocation at = Sheets.getBannerMaterial(p.unwrapKey().get()).texture();
            try (var in = Minecraft.getInstance().getResourceManager().open(new ResourceLocation(at.getNamespace(), "textures/" + at.getPath() + ".png")); NativeImage img = NativeImage.read(in)) {
                int k = Math.max(1, img.getWidth() / 64);
                for (int i = 0; i < now.length; i++) {
                    int c = img.getPixelRGBA((1 + i % W) * k, (1 + i / W) * k), a = c >>> 24;
                    if (a < 8) continue;
                    int under = now[i] == NONE ? ground : now[i], mix = 0;
                    for (int s = 16; s >= 0; s -= 8) mix |= ((dye >> s & 255) * a + (under >> s & 255) * (255 - a)) / 255 << s;
                    now[i] = mix;
                }
            } catch (IOException e) { MineCommunism.LOG.warn("Cannot read the pattern {}: {}", at, e.toString()); }
        }
        if (now != null) for (int i = 0; i < now.length; i++) if (now[i] == ground) now[i] = NONE;
        return now == null ? empty(ground) : new Flag(ground, now);
    }
    static int dye(DyeColor d) { float[] c = d.getTextureDiffuseColors(); return Math.round(c[0] * 255) << 16 | Math.round(c[1] * 255) << 8 | Math.round(c[2] * 255); }

    /** The flag as the game draws it. The dots lie where a banner has its cloth: from (1, 1) in a square of 64. */
    static final class Picture {
        final ResourceLocation id;
        float[] ground;
        private final DynamicTexture tex = new DynamicTexture(64, 64, true);

        Picture(Flag f) { id = Minecraft.getInstance().getTextureManager().register("minecommunism_flag", tex); set(f); }
        void set(Flag f) {
            ground = new float[]{(f.ground >> 16 & 255) / 255f, (f.ground >> 8 & 255) / 255f, (f.ground & 255) / 255f};
            NativeImage img = tex.getPixels();
            if (img == null) return;
            for (int i = 0; i < f.dots.length; i++) {
                int c = f.dots[i];
                img.setPixelRGBA(1 + i % W, 1 + i / W, c == NONE ? 0 : 0xFF000000 | (c & 255) << 16 | c & 0xFF00 | c >> 16 & 255);
            }
            tex.upload();
        }
        void free() { Minecraft.getInstance().getTextureManager().release(id); }
    }
}
