package io.github.dryjorse.minecommunism;

import net.minecraft.Util;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.DyeColor;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Where the owner of a colony draws its flag. */
abstract class FlagScreen extends CraftScreen {
    private enum Tool { PEN("Карандаш"), FILL("Заливка"), ERASER("Ластик"), PICK("Пипетка"); final String label; Tool(String l) { label = l; } }
    private static final int MAX_UNDO = 60;
    private static final long MAX_FILE = 20_000_000;

    /** What is being drawn, until it is saved or thrown away; closing the window does not lose it. */
    private static final class Draft { Flag flag; final ArrayDeque<Flag> back = new ArrayDeque<>(), ahead = new ArrayDeque<>(); Draft(Flag f) { flag = f; } }
    private static final Map<String, Draft> drafts = new HashMap<>();
    /** the colony whose flag is open, "" none */
    private static String drawing = "";

    private Tool tool = Tool.PEN;
    private int size = 1, colour = 0xB02E26;
    private float hue, sat, val;
    private boolean choosing;

    FlagScreen(Component title) { super(title); paint(colour); }
    static void forget() { drafts.clear(); drawing = ""; }

    Model.Colony drawn() { return s == null || s.me.capes == null ? null : s.me.capes.stream().filter(c -> c.mine && c.id.equals(drawing)).findFirst().orElse(null); }
    /** the section with the cloak is open: only there the mouse and the keys belong to the drawing */
    abstract boolean flagPage();
    boolean drawing() { return flagPage() && drawn() != null; }
    void draw(Model.Colony c) { drawing = c.id; drafts.computeIfAbsent(c.id, k -> new Draft(kept(c))); show(); toTop(); }
    private void leave() { drawing = ""; Cape.trial(null); toTop(); }
    @Override public void removed() { Cape.trial(null); super.removed(); }

    /** The flag as the server has it. */
    private static Flag kept(Model.Colony c) { Flag f = c.draw == null ? null : Flag.of(c.draw); return f == null ? Flag.ofTownHall(c.flag) : f; }
    private Draft draft() { Model.Colony c = drawn(); return drafts.computeIfAbsent(c.id, k -> new Draft(kept(c))); }
    private void show() { Cape.trial(draft().flag); }

    /** A new flag instead of the one there is, which can be taken back. */
    private void change(Flag f) {
        Draft d = draft();
        if (f.same(d.flag)) return;
        keep(d);
        d.flag = f;
        show();
    }
    private static void keep(Draft d) { d.back.push(d.flag); d.ahead.clear(); if (d.back.size() > MAX_UNDO) d.back.removeLast(); }
    private void step(boolean back) {
        Draft d = draft();
        var from = back ? d.back : d.ahead; var to = back ? d.ahead : d.back;
        if (from.isEmpty()) return;
        to.push(d.flag); d.flag = from.pop();
        show();
    }

    // ---------- the page

    private int cx, cy, cell, px, py;
    private static final int PICK_W = 100, PICK_H = 50, HUE_H = 9;

    /** view: how much of the page is seen at once; self draws the player and returns nothing */
    int flag(int x, int y, int cw, int view) {
        Model.Colony c = drawn();
        Draft d = draft();
        if (!Cape.trying()) show();
        cell = Mth.clamp(Math.min((view - 18) / Flag.H, (cw - 180) / Flag.W), 3, 8);
        int w = Flag.W * cell, h = Flag.H * cell, left = x + w + 12, rw = cw - w - 12;
        cx = x + 1; cy = y + 1;
        box(x, y, w + 2, h + 2, 0xFF000000 | d.flag.ground, line);
        picture(Cape.trialPicture(), cx, cy, w, h);
        if (cell > 4) {
            for (int i = 1; i < Flag.W; i++) rect(cx + i * cell, cy, 1, h, 0x18000000);
            for (int i = 1; i < Flag.H; i++) rect(cx, cy + i * cell, w, 1, 0x18000000);
        }
        if (on(mx, my, cx, cy, w, h) && tool != Tool.FILL && tool != Tool.PICK) {
            int a = corner((mx - cx) / cell), b = corner((my - cy) / cell), x1 = Math.max(0, a), y1 = Math.max(0, b), x2 = Math.min(Flag.W, a + size), y2 = Math.min(Flag.H, b + size);
            frame(cx + x1 * cell, cy + y1 * cell, (x2 - x1) * cell, (y2 - y1) * cell, WHITE);
        }

        int ry = y;
        button("← Назад", left, ry, Look.GHOST, true, this::leave);
        String save = "Сохранить";
        boolean differs = c.draw == null || !d.flag.same(Flag.of(c.draw));
        button(save, left + rw - buttonWidth(save), ry, Look.GO, !working && differs, () -> run("PATCH", "/api/me", Map.of("flag", c.id, "drawing", d.flag.text()), r -> "Флаг сохранён, его видят все, кто носит плащ колонии", r -> {}));
        ry += 20;
        textFit("Флаг колонии «" + c.name + "»", left, ry, rw, ink);
        ry += 13;
        Flow f = new Flow(left, ry, rw, 18);
        for (Tool t : Tool.values()) { f.place(buttonWidth(t.label)); button(t.label, f.x, f.y, t == tool ? Look.GO : Look.PLAIN, true, () -> tool = t); }
        ry = f.y + 18;
        text("Толщина:", left, ry + 4, mut);
        int bx = left + width("Толщина:") + 5;
        for (int n : new int[]{1, 2, 4}) bx = button(String.valueOf(n), bx, ry, 18, n == size ? Look.GO : Look.PLAIN, true, () -> size = n) + 3;
        bx += 6;
        button("↶", bx, ry, 18, Look.PLAIN, !d.back.isEmpty(), () -> step(true)); tip(bx, ry, 18, BTN_H, "Отменить (Ctrl+Z)");
        button("↷", bx + 21, ry, 18, Look.PLAIN, !d.ahead.isEmpty(), () -> step(false)); tip(bx + 21, ry, 18, BTN_H, "Вернуть (Ctrl+Y)");
        ry += 21;

        // the colour: any from the square, one of the dyes or typed in
        String typed = texts.getOrDefault("flag-hex", "").replace("#", "").strip();
        if (typed.matches("[0-9a-fA-F]{6}") && Integer.parseInt(typed, 16) != colour) { colour = Integer.parseInt(typed, 16); hsv(); }
        px = left; py = ry;
        for (int i = 0; i < PICK_W; i += 2) shade(px + i, py, 2, PICK_H, 0xFF000000 | Mth.hsvToRgb(hue, i / (PICK_W - 2f), 1), 0xFF000000);
        for (int i = 0; i < PICK_W; i += 2) rect(px + i, py + PICK_H + 2, 2, HUE_H, 0xFF000000 | Mth.hsvToRgb(Math.min(i / (float) PICK_W, 0.999f), 1, 1));
        frame(px + Math.round(sat * (PICK_W - 1)) - 2, py + Math.round((1 - val) * (PICK_H - 1)) - 2, 5, 5, val > 0.6f && sat < 0.5f ? BLACK : WHITE);
        frame(px + Math.round(hue * (PICK_W - 1)) - 1, py + PICK_H + 1, 3, HUE_H + 2, WHITE);
        int dx = px + PICK_W + 8;
        box(dx, ry, 17, 17, 0xFF000000 | colour, line);
        input("flag-hex", "RRGGBB", false, dx + 20, ry, Math.min(56, left + rw - dx - 20), null);
        for (int i = 0; i < 16; i++) {
            int dye = Flag.dye(DyeColor.byId(i)), qx = dx + i % 6 * 13, qy = ry + 21 + i / 6 * 13;
            box(qx, qy, 12, 12, 0xFF000000 | dye, dye == colour ? GOLD : line);
            hit(qx, qy, 12, 12, "dye " + i, () -> { click(); paint(dye); });
        }
        ry += PICK_H + HUE_H + 8;

        f = new Flow(left, ry, rw, 18);
        String cloak = "Плащ этого цвета", hall = "Взять из ратуши", clear = "Очистить", file = "Своя картинка", back = "Удалить рисунок";
        f.place(buttonWidth(cloak)); button(cloak, f.x, f.y, Look.PLAIN, d.flag.ground != colour, () -> change(new Flag(colour, draft().flag.dots)));
        f.place(buttonWidth(file)); button(file, f.x, f.y, Look.PLAIN, !choosing, this::choose); tip(f.x, f.y, buttonWidth(file), BTN_H, "Выбрать файл PNG или JPG. Его можно и перетащить в окно игры");
        f.place(buttonWidth(hall)); button(hall, f.x, f.y, Look.PLAIN, true, () -> change(Flag.ofTownHall(c.flag))); tip(f.x, f.y, buttonWidth(hall), BTN_H, "Начать рисунок с флага, который собран в ратуше");
        f.place(buttonWidth(clear)); button(clear, f.x, f.y, Look.PLAIN, true, () -> change(Flag.empty(draft().flag.ground)));
        if (c.draw != null) {
            f.place(confirmWidth("flag-back", back, "Точно удалить?"));
            confirm("flag-back", back, "Точно удалить?", f.x, f.y, Look.PLAIN, !working, () -> run("PATCH", "/api/me", Map.of("flag", c.id, "drawing", ""), r -> "На плаще снова флаг из ратуши", r -> { drafts.remove(c.id); leave(); }));
        }
        ry = f.y + 20;
        ry = wrap("Рисунок виден на спине плаща у всей колонии. Знамёна в мире остаются с флагом из ратуши.", left, ry, rw, mut) + 6;
        int sh = 130;
        box(left, ry, Math.min(rw, 104), sh, card, line);
        self(left + 1, ry + 1, Math.min(rw, 104) - 2, sh - 2);
        return Math.max(y + h + 2, ry + sh) + 8;
    }
    abstract void self(int x, int y, int w, int h);

    private void frame(int x, int y, int w, int h, int c) { rect(x, y, w, 1, c); rect(x, y + h - 1, w, 1, c); rect(x, y + 1, 1, h - 2, c); rect(x + w - 1, y + 1, 1, h - 2, c); }
    private void paint(int c) { colour = c; hsv(); texts.put("flag-hex", String.format("%06X", c)); if (tool == Tool.ERASER || tool == Tool.PICK) tool = Tool.PEN; }
    private void hsv() {
        float r = (colour >> 16 & 255) / 255f, g = (colour >> 8 & 255) / 255f, b = (colour & 255) / 255f, max = Math.max(r, Math.max(g, b)), span = max - Math.min(r, Math.min(g, b));
        val = max; sat = max == 0 ? 0 : span / max;
        if (span > 0) hue = Mth.positiveModulo((max == r ? (g - b) / span : max == g ? 2 + (b - r) / span : 4 + (r - g) / span) / 6, 1);
    }

    // ---------- the mouse. The flag, the square and the strip take it from the press to the release

    private enum Held { NO, FLAG, SQUARE, STRIP }
    private Held held = Held.NO;
    private int lastX, lastY;

    /** True when the press belongs to the drawing. */
    boolean press(double x, double y, int button) {
        held = Held.NO;
        if (button != 0 || !drawing() || choosingFromList()) return false;
        if (on(x, y, cx, cy, Flag.W * cell, Flag.H * cell)) held = Held.FLAG;
        else if (on(x, y, px, py, PICK_W, PICK_H)) held = Held.SQUARE;
        else if (on(x, y, px, py + PICK_H + 1, PICK_W, HUE_H + 2)) held = Held.STRIP;
        else return false;
        blur();
        if (held != Held.FLAG) { drag(x, y); return true; }
        int a = (int) (x - cx) / cell, b = (int) (y - cy) / cell;
        Draft d = draft();
        if (tool == Tool.PICK) { int c = d.flag.dots[b * Flag.W + a]; paint(c == Flag.NONE ? d.flag.ground : c); held = Held.NO; }
        else if (tool == Tool.FILL) { fill(a, b); held = Held.NO; }
        else {
            keep(d);
            d.flag = new Flag(d.flag.ground, d.flag.dots.clone());
            lastX = a; lastY = b;
            line(a, b);
        }
        return true;
    }
    boolean drag(double x, double y) {
        if (!drawing()) held = Held.NO; // the colony may be gone meanwhile
        switch (held) {
            case NO -> { return false; }
            case FLAG -> line((int) Math.floor((x - cx) / cell), (int) Math.floor((y - cy) / cell));
            case SQUARE -> { sat = (float) Mth.clamp((x - px) / (PICK_W - 1), 0, 1); val = 1 - (float) Mth.clamp((y - py) / (PICK_H - 1), 0, 1); mix(); }
            case STRIP -> { hue = (float) Mth.clamp((x - px) / (PICK_W - 1), 0, 0.999); mix(); }
        }
        return true;
    }
    /** The place in the square stays even where the colour alone does not tell it: in black and grey. */
    private void mix() { float a = hue, b = sat, c = val; paint(Mth.hsvToRgb(hue, sat, val) & 0xFFFFFF); hue = a; sat = b; val = c; }
    @Override public boolean mouseReleased(double x, double y, int button) {
        if (held == Held.FLAG && drawing()) { // a stroke that changed nothing is no step
            Draft d = draft();
            if (!d.back.isEmpty() && d.back.peek().same(d.flag)) d.back.pop();
        }
        held = Held.NO;
        return super.mouseReleased(x, y, button);
    }

    private int corner(int at) { return at - (size - 1) / 2; }
    /** From the last place to this one: the mouse jumps over dots when it is fast. */
    private void line(int x, int y) {
        int[] dots = draft().flag.dots;
        int c = tool == Tool.ERASER ? Flag.NONE : colour, n = Math.min(2000, Math.max(1, Math.max(Math.abs(x - lastX), Math.abs(y - lastY))));
        for (int k = 0; k <= n; k++) {
            int a = corner(Math.round(Mth.lerp(k / (float) n, lastX, x))), b = corner(Math.round(Mth.lerp(k / (float) n, lastY, y)));
            for (int i = Math.max(0, b); i < Math.min(Flag.H, b + size); i++) for (int j = Math.max(0, a); j < Math.min(Flag.W, a + size); j++) dots[i * Flag.W + j] = c;
        }
        lastX = x; lastY = y;
        show();
    }
    private void fill(int x, int y) {
        Flag f = draft().flag;
        int[] dots = f.dots.clone();
        int from = dots[y * Flag.W + x];
        if (from == colour) return;
        ArrayDeque<Integer> todo = new ArrayDeque<>(List.of(y * Flag.W + x));
        while (!todo.isEmpty()) {
            int i = todo.pop(), a = i % Flag.W;
            if (dots[i] != from) continue;
            dots[i] = colour;
            if (a > 0) todo.push(i - 1);
            if (a < Flag.W - 1) todo.push(i + 1);
            if (i >= Flag.W) todo.push(i - Flag.W);
            if (i < dots.length - Flag.W) todo.push(i + Flag.W);
        }
        change(new Flag(f.ground, dots));
    }
    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (!typing() && drawing() && held == Held.NO && hasControlDown()) {
            if (key == 'Z' && !Screen.hasShiftDown()) { step(true); return true; }
            if (key == 'Y' || key == 'Z') { step(false); return true; }
        }
        return super.keyPressed(key, scan, mods);
    }
    /** for automatic screenshots: a stroke over the dots, x and y in turn */
    public void stroke(int... at) {
        for (int i = 0; i < at.length; i += 2) {
            double x = cx + (at[i] + 0.5) * cell, y = cy + (at[i + 1] + 0.5) * cell;
            if (i == 0) mouseClicked(x, y, 0); else mouseDragged(x, y, 0, 0, 0);
        }
        mouseReleased(0, 0, 0);
    }

    // ---------- a picture from a file

    @Override public void onFilesDrop(List<Path> files) { if (drawing() && !files.isEmpty()) load(drawn().id, files.get(0)); }

    private void choose() {
        choosing = true;
        String id = drawn().id;
        // the system's window: the game goes on behind it
        Thread t = new Thread(() -> {
            String got = null;
            try (MemoryStack m = MemoryStack.stackPush()) {
                PointerBuffer kinds = m.mallocPointer(5);
                for (String k : List.of("*.png", "*.jpg", "*.jpeg", "*.gif", "*.bmp")) kinds.put(m.UTF8(k));
                got = TinyFileDialogs.tinyfd_openFileDialog("Картинка для флага", null, kinds.flip(), "Картинки", false);
            } catch (RuntimeException | LinkageError e) { MineCommunism.LOG.warn("Cannot open the window for a file", e); }
            String path = got;
            minecraft.execute(() -> { choosing = false; if (path != null) load(id, Path.of(path)); });
        }, "MineCommunism file");
        t.setDaemon(true);
        t.start();
    }

    private void load(String id, Path file) {
        Util.ioPool().execute(() -> {
            int[] dots = null;
            try {
                BufferedImage img = Files.size(file) > MAX_FILE ? null : ImageIO.read(file.toFile());
                if (img != null) dots = small(img);
            } catch (java.io.IOException | RuntimeException e) { MineCommunism.LOG.warn("Cannot read a picture: {}", e.toString()); }
            int[] got = dots;
            minecraft.execute(() -> {
                if (got == null) { say("Не получилось открыть файл. Подойдёт картинка PNG или JPG", true, null); return; }
                Model.Colony c = drawn();
                if (!drawing() || !c.id.equals(id)) return;
                change(new Flag(draft().flag.ground, got));
                say("Картинка на флаге, её можно дорисовать", false, null);
            });
        });
    }
    /** The whole picture in the middle of the flag, each dot the mean of what it covers. */
    static int[] small(BufferedImage img) {
        int[] dots = new int[Flag.W * Flag.H];
        Arrays.fill(dots, Flag.NONE);
        double k = Math.max(img.getWidth() / (double) Flag.W, img.getHeight() / (double) Flag.H);
        int w = Mth.clamp((int) Math.round(img.getWidth() / k), 1, Flag.W), h = Mth.clamp((int) Math.round(img.getHeight() / k), 1, Flag.H), ox = (Flag.W - w) / 2, oy = (Flag.H - h) / 2;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int x1 = (int) ((long) x * img.getWidth() / w), x2 = Math.max(x1 + 1, (int) ((x + 1L) * img.getWidth() / w)), y1 = (int) ((long) y * img.getHeight() / h), y2 = Math.max(y1 + 1, (int) ((y + 1L) * img.getHeight() / h));
            long a = 0, r = 0, g = 0, b = 0, n = 0;
            for (int j = y1; j < y2; j++) for (int i = x1; i < x2; i++) {
                int c = img.getRGB(i, j), o = c >>> 24;
                a += o; r += (long) (c >> 16 & 255) * o; g += (long) (c >> 8 & 255) * o; b += (long) (c & 255) * o; n++;
            }
            if (a >= n * 128) dots[(oy + y) * Flag.W + ox + x] = (int) (r / a) << 16 | (int) (g / a) << 8 | (int) (b / a);
        }
        return dots;
    }
}
