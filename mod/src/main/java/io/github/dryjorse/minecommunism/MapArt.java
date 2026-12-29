package io.github.dryjorse.minecommunism;

import java.util.HashMap;
import java.util.Map;

/**
 * The land of a colony as a cloth, a dot for a block: the whole flag fits inside the land, its ground goes on to the edge, and a trim runs along it.
 * Plain numbers only, colours are 0xRRGGBB.
 */
final class MapArt {
    private MapArt() {}
    /** blocks from the edge: a dark line, the coloured band, a dark line, and the cloth begins; a strip one chunk wide still has some cloth */
    private static final int TRIM = 7;
    private static final float LINE = 1.5f, BAND = 5.5f;
    private static final int DARK = 0x15110D, CREAM = 0xF2E3B8;
    /** the flag is twice as high as wide; it may be made wider to fill the land, up to this */
    private static final double WIDEST = 0.7;

    /** The picture with alpha, 0xAARRGGBB: the trim is solid, the cloth as asked. */
    record Picture(int w, int h, int[] dots, boolean[] trim) {}

    /** land[z][x]: chunks of the colony within what it fits into; flag: fw × fh colours. */
    static Picture paint(boolean[][] land, int[] flag, int fw, int fh, int colour) {
        int ch = land.length, cw = land[0].length, w = cw * 16, h = ch * 16;
        int[] out = new int[w * h];
        boolean[] trim = new boolean[w * h];
        Cloth cloth = new Cloth(flag, fw, fh, place(land, cw, ch));
        int band = far(colour, cloth.ground) ? colour : far(CREAM, cloth.ground) ? CREAM : DARK;
        boolean[] deep = new boolean[w * h];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) deep[y * w + x] = in(land, x, y) && (inner(land, x >> 4, y >> 4) || away(land, x, y));
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            if (!in(land, x, y)) continue;
            int at = y * w + x;
            float depth = deep[at] ? TRIM : TRIM - to(deep, w, h, x, y);
            if (depth < 0) continue; // the corner is round
            trim[at] = depth < TRIM;
            out[at] = 0xFF000000 | (depth < LINE ? DARK : depth < BAND ? band : depth < TRIM ? DARK : cloth.at(x + 0.5, y + 0.5));
        }
        return new Picture(w, h, out, trim);
    }

    private static boolean in(boolean[][] land, int x, int y) { return x >= 0 && y >= 0 && y >> 4 < land.length && x >> 4 < land[0].length && land[y >> 4][x >> 4]; }
    private static boolean inner(boolean[][] land, int cx, int cz) {
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) if (!in(land, cx + x << 4, cz + z << 4)) return false;
        return true;
    }
    /** No foreign block closer than the trim is wide. */
    private static boolean away(boolean[][] land, int x, int y) {
        for (int i = -TRIM; i <= TRIM; i++) for (int j = -TRIM; j <= TRIM; j++) if (i * i + j * j <= TRIM * TRIM && !in(land, x + i, y + j)) return false;
        return true;
    }
    private static float to(boolean[] deep, int w, int h, int x, int y) {
        int best = Integer.MAX_VALUE;
        for (int i = -TRIM; i <= TRIM; i++) for (int j = -TRIM; j <= TRIM; j++) {
            int a = x + i, b = y + j, d = i * i + j * j;
            if (d < best && a >= 0 && b >= 0 && a < w && b < h && deep[b * w + a]) best = d;
        }
        return best == Integer.MAX_VALUE ? TRIM + 1 : (float) Math.sqrt(best);
    }

    private record Place(double x, double y, double w, double h) {}
    /** Where the whole flag is seen the biggest: among all rectangles of chunks inside the land, the nearer to its middle the better. */
    private static Place place(boolean[][] land, int cw, int ch) {
        int[][] sum = new int[ch + 1][cw + 1];
        double mx = 0, my = 0;
        for (int z = 0; z < ch; z++) for (int x = 0; x < cw; x++) {
            sum[z + 1][x + 1] = sum[z][x + 1] + sum[z + 1][x] - sum[z][x] + (land[z][x] ? 1 : 0);
            if (land[z][x]) { mx += x * 16 + 8; my += z * 16 + 8; }
        }
        int all = Math.max(1, sum[ch][cw]);
        mx /= all; my /= all;
        Place best = new Place(0, 0, cw * 16, ch * 16);
        double top = -1;
        for (int z = 0; z < ch; z++) for (int x = 0; x < cw; x++) for (int b = z + 1; b <= ch; b++) {
            if (!land[b - 1][x]) break;
            for (int r = x + 1; r <= cw; r++) {
                if (sum[b][r] - sum[z][r] - sum[b][x] + sum[z][x] != (r - x) * (b - z)) break;
                double in = TRIM + 2, rw = (r - x) * 16 - 2 * in, rh = (b - z) * 16 - 2 * in;
                if (rw <= 0 || rh <= 0) { rw = Math.max(rw, 1); rh = Math.max(rh, 1); }
                double w = Math.min(rw, rh * WIDEST), h = Math.min(rh, w * 2);
                // as near to the middle as the rectangle lets it
                double px = Math.max(x * 16 + in, Math.min(r * 16 - in - w, mx - w / 2)), py = Math.max(z * 16 + in, Math.min(b * 16 - in - h, my - h / 2));
                double score = w * h - 0.05 * Math.hypot(px + w / 2 - mx, py + h / 2 - my);
                if (score > top) { top = score; best = new Place(px, py, w, h); }
            }
        }
        return best;
    }

    /** The flag at its place; stripes go on to the edge of the land, and so does the ground. */
    private static final class Cloth {
        final int[] dots; final int w, h, ground; final Place p;
        /** the colour of a row or a column that is all alike, -1 otherwise */
        final int[] row, column;
        Cloth(int[] dots, int w, int h, Place p) {
            this.dots = dots; this.w = w; this.h = h; this.p = p;
            row = new int[h]; column = new int[w];
            for (int y = 0; y < h; y++) { row[y] = dots[y * w]; for (int x = 1; x < w; x++) if (dots[y * w + x] != row[y]) row[y] = -1; }
            for (int x = 0; x < w; x++) { column[x] = dots[x]; for (int y = 1; y < h; y++) if (dots[y * w + x] != column[x]) column[x] = -1; }
            // the ground: what the flag has most along its edge
            Map<Integer, Integer> edge = new HashMap<>();
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) if (x == 0 || y == 0 || x == w - 1 || y == h - 1) edge.merge(dots[y * w + x], 1, Integer::sum);
            ground = edge.entrySet().stream().max(Map.Entry.comparingByValue()).orElseThrow().getKey();
        }
        int at(double bx, double by) {
            int x = (int) Math.floor((bx - p.x) * w / p.w), y = (int) Math.floor((by - p.y) * h / p.h);
            boolean ix = x >= 0 && x < w, iy = y >= 0 && y < h;
            if (ix && iy) return dots[y * w + x];
            int r = row[Math.max(0, Math.min(h - 1, y))], c = column[Math.max(0, Math.min(w - 1, x))];
            if (iy) return r >= 0 ? r : c >= 0 ? c : ground;
            if (ix) return c >= 0 ? c : r >= 0 ? r : ground;
            return r >= 0 ? r : c >= 0 ? c : ground;
        }
    }
    private static boolean far(int a, int b) { return Math.abs((a >> 16 & 255) - (b >> 16 & 255)) + Math.abs((a >> 8 & 255) - (b >> 8 & 255)) + Math.abs((a & 255) - (b & 255)) > 130; }
}
