package io.github.dryjorse.minecommunism;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;
import java.util.function.IntUnaryOperator;

/**
 * The site's look drawn every frame from the current state: blocks with thick borders, bevelled buttons, bars.
 * Controls register the area they were drawn in; a click goes to the topmost one under the mouse.
 * With {@link #dry} set nothing is drawn, which is how a card learns its height first.
 */
abstract class Ui extends Screen {
    private record Hit(int x1, int y1, int x2, int y2, String name, Runnable run) {}

    /** colours of the site's stylesheet, light and dark */
    int bg, card, ink, mut, line, grass, grass2, btn, field, soft, row, ok, mid, no;
    static final int DIRT = 0xFF7A5232, DIRT2 = 0xFF5D3D24, DIRT3 = 0xFF8D6240, GOLD = 0xFFF3C623, RED = 0xFFC8341F, WHITE = 0xFFFFFFFF, BLACK = 0xFF1C1E1B;

    GuiGraphics g;
    boolean dry;
    int mx, my;
    private final List<Hit> hits = new ArrayList<>();
    private int clipTop, clipBottom;
    /** the last clip, kept for clicks between frames */
    private int viewTop, viewBottom;
    private String tip;

    // the one field being typed in
    private String focus;
    private String text = "";
    /** numeric: a counter, committed on leaving; digits: a text field that takes only digits */
    private boolean numeric, digits;
    private IntConsumer commit;
    private Runnable enter;
    /** what is typed in named text fields */
    final Map<String, String> texts = new HashMap<>();

    Ui(Component title) { super(title); }

    void theme(boolean dark) {
        bg = dark ? 0xFF161817 : 0xFFF7F7F3; card = dark ? 0xFF232624 : 0xFFFFFFFF; ink = dark ? 0xFFECEEE8 : BLACK; mut = dark ? 0xFFA6ABA0 : 0xFF5B6057;
        line = dark ? 0xFF050605 : BLACK; grass = dark ? 0xFF41722A : 0xFF5E9A34; grass2 = dark ? 0xFF2F5620 : 0xFF4A7D27; btn = dark ? 0xFF4A4E4A : 0xFFD4D4CF;
        field = dark ? 0xFF151716 : 0xFFFFFFFF; soft = dark ? 0xFF3A3E3A : 0xFFD5D7D0; row = dark ? 0xFF1C1F1D : 0xFFFBFBF9;
        ok = dark ? 0xFF86D863 : 0xFF2D7A1D; mid = dark ? 0xFFF3C623 : 0xFF8F6300; no = dark ? 0xFF8D9288 : 0xFF777B73;
    }

    void begin(GuiGraphics graphics, int mouseX, int mouseY) {
        g = graphics; mx = mouseX; my = mouseY; hits.clear(); tip = null; dry = false;
        clipTop = 0; clipBottom = height;
        hintAt = null;
        if (picker != null) mx = my = -1000; // nothing under the list reacts
    }

    void clip(int x1, int y1, int x2, int y2) { g.enableScissor(x1, y1, x2, y2); viewTop = clipTop = y1; viewBottom = clipBottom = y2; }
    void unclip() { g.disableScissor(); clipTop = 0; clipBottom = height; }

    void end(int mouseX, int mouseY) {
        mx = mouseX; my = mouseY;
        overlays();
        if (tip != null) g.renderTooltip(font, Component.literal(tip), mx, my);
    }

    // ---------- primitives

    private boolean hidden(int y, int h) { return dry || y >= clipBottom || y + h <= clipTop; }
    boolean over(int x, int y, int w, int h) { return mx >= x && mx < x + w && my >= Math.max(y, clipTop) && my < Math.min(y + h, clipBottom) && my < y + h; }
    void hit(int x, int y, int w, int h, Runnable r) { hit(x, y, w, h, "", r); }
    void hit(int x, int y, int w, int h, String name, Runnable r) {
        if (!hidden(y, h)) hits.add(new Hit(x, Math.max(y, clipTop), x + w, Math.min(y + h, clipBottom), name, r));
    }
    /** for automatic screenshots: clicks the visible button, option or field with this name */
    public boolean clickOn(String name, boolean last) {
        Hit found = null;
        for (Hit h : hits) if (h.name.equals(name) && (found == null || last)) found = h;
        return found != null && mouseClicked((found.x1 + found.x2) / 2.0, (found.y1 + found.y2) / 2.0, 0);
    }
    void tip(int x, int y, int w, int h, String s) { if (!hidden(y, h) && over(x, y, w, h)) tip = s; }

    void rect(int x, int y, int w, int h, int color) { if (!hidden(y, h) && w > 0) g.fill(x, y, x + w, y + h, color); }
    void box(int x, int y, int w, int h, int fill, int border) { rect(x, y, w, h, border); rect(x + 1, y + 1, w - 2, h - 2, fill); }

    void shade(int x, int y, int w, int h, int top, int bottom) { if (!hidden(y, h)) g.fillGradient(x, y, x + w, y + h, top, bottom); }
    /** the dots of a flag */
    void picture(Flag.Picture p, int x, int y, int w, int h) {
        if (p == null || hidden(y, h)) return;
        RenderSystem.enableBlend();
        g.blit(p.id, x, y, w, h, 1, 1, Flag.W, Flag.H, 64, 64);
        RenderSystem.disableBlend();
    }
    /** the place is under the mouse and not scrolled away */
    boolean on(double x, double y, int rx, int ry, int rw, int rh) { return x >= rx && x < rx + rw && y >= Math.max(ry, viewTop) && y < Math.min(ry + rh, viewBottom); }
    boolean choosingFromList() { return picker != null; }

    int width(String s) { return font.width(s); }
    String fit(String s, int w) {
        if (w <= 0) return "";
        return width(s) <= w ? s : font.plainSubstrByWidth(s, Math.max(0, w - width("…"))) + "…";
    }
    void text(String s, int x, int y, int color) { if (!hidden(y, 9)) g.drawString(font, s, x, y, color, false); }
    /** cut to the width; the whole text is shown in a tooltip */
    void textFit(String s, int x, int y, int w, int color) {
        String f = fit(s, w);
        text(f, x, y, color);
        if (!f.equals(s)) tip(x, y - 1, w, 11, s);
    }
    void bold(String s, int x, int y, int color) { text(s, x, y, color); if (!hidden(y, 9)) g.drawString(font, s, x + .5f, y, color, false); }
    void big(String s, int x, int y, float scale, int color, boolean shadow) {
        if (hidden(y, Math.round(9 * scale))) return;
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1);
        g.drawString(font, s, 0, 0, color, shadow);
        g.pose().popPose();
    }
    int wrap(String s, int x, int y, int w, int color) {
        for (FormattedCharSequence l : font.split(Component.literal(s), w)) {
            if (!hidden(y, 9)) g.drawString(font, l, x, y, color, false);
            y += 10;
        }
        return y;
    }

    // ---------- pieces of the site

    /** A card around whatever {@code body} draws; body gets the y to start at and returns where it ended. */
    int card(int x, int y, int w, int border, IntUnaryOperator body) {
        boolean was = dry;
        dry = true;
        int h = body.applyAsInt(y + 8) + 8 - y;
        dry = was;
        box(x, y, w, h, card, border);
        rect(x + 1, y + h - 3, w - 2, 2, 0x12000000);
        body.applyAsInt(y + 8);
        return y + h;
    }

    void bar(int x, int y, int w, int h, double v) {
        box(x, y, w, h, field, line);
        rect(x + 1, y + 1, (int) Math.round((w - 2) * Math.min(1, Math.max(0, v))), h - 2, grass);
    }

    enum Look { PLAIN, GO, GHOST, DANGER }
    static final int BTN_H = 15;
    int buttonWidth(String s) { return width(s) + 10; }

    int button(String s, int x, int y, Look look, boolean enabled, Runnable run) { return button(s, x, y, buttonWidth(s), look, enabled, run); }
    /** returns the x just after the button */
    int button(String s, int x, int y, int w, Look look, boolean enabled, Runnable run) {
        boolean hot = enabled && over(x, y, w, BTN_H);
        int face = look == Look.GO ? grass : look == Look.DANGER ? RED : look == Look.GHOST ? 0 : btn;
        if (look == Look.GHOST) {
            int c = hot ? ink : mut;
            rect(x, y, w, 1, c); rect(x, y + BTN_H - 1, w, 1, c); rect(x, y, 1, BTN_H, c); rect(x + w - 1, y, 1, BTN_H, c);
        } else {
            box(x, y, w, BTN_H, face, line);
            rect(x + 1, y + 1, w - 2, 1, 0x50FFFFFF); rect(x + 1, y + 1, 1, BTN_H - 2, 0x50FFFFFF);
            rect(x + 1, y + BTN_H - 2, w - 2, 1, 0x40000000); rect(x + w - 2, y + 1, 1, BTN_H - 2, 0x40000000);
            if (hot) rect(x + 1, y + 1, w - 2, BTN_H - 2, 0x18FFFFFF);
        }
        text(s, x + (w - width(s) + 1) / 2, y + 4, look == Look.GO || look == Look.DANGER ? WHITE : look == Look.GHOST && !hot ? mut : ink);
        if (!enabled) rect(x, y, w, BTN_H, card & 0xFFFFFF | 0x90000000);
        else hit(x, y, w, BTN_H, s, () -> { click(); run.run(); });
        return x + w;
    }

    int check(String s, boolean on, int x, int y, Runnable run) {
        int w = 13 + width(s);
        box(x, y + 3, 9, 9, on ? grass : field, over(x, y, w, BTN_H) ? ink : mut);
        if (on) { rect(x + 2, y + 7, 2, 2, WHITE); rect(x + 3, y + 8, 2, 2, WHITE); rect(x + 5, y + 6, 1, 3, WHITE); rect(x + 6, y + 5, 1, 2, WHITE); }
        text(s, x + 13, y + 4, ink);
        hit(x, y, w, BTN_H, () -> { click(); run.run(); });
        return x + w;
    }

    static final int COUNTER_W = 62;
    /** − [count] +, the count can be typed */
    int counter(String id, int value, int max, int x, int y, IntConsumer change) {
        button("−", x, y, 14, Look.PLAIN, value > 0, () -> change.accept(value - 1));
        boolean on = id.equals(focus);
        box(x + 15, y, 32, BTN_H, field, on ? GOLD : line);
        String s = on ? text + (blink() ? "_" : "") : String.valueOf(value);
        text(s, x + 31 - width(on ? text : s) / 2, y + 4, ink);
        hit(x + 15, y, 32, BTN_H, () -> { focus(id, "", true, null); commit = change; });
        button("+", x + 48, y, 14, Look.PLAIN, value < max, () -> change.accept(value + 1));
        return x + COUNTER_W;
    }

    void input(String id, String hint, boolean secret, int x, int y, int w, Runnable onEnter) {
        boolean on = id.equals(focus);
        String v = texts.getOrDefault(id, "");
        box(x, y, w, 17, field, on ? GOLD : line);
        String s = secret ? "•".repeat(v.length()) : v;
        while (width(s) > w - 12 && !s.isEmpty()) s = s.substring(1);
        if (v.isEmpty() && !on) text(fit(hint, w - 8), x + 4, y + 5, mut);
        else text(s + (on && blink() ? "_" : ""), x + 4, y + 5, ink);
        hit(x, y, w, 17, id, () -> focus(id, v, false, onEnter));
    }
    void focus(String id, String start, boolean number, Runnable onEnter) { focus = id; text = start; numeric = number; digits = false; enter = onEnter; commit = null; }
    /** a field for a name of a thing, with hints from {@code pool} */
    void input(String id, String hint, List<String> pool, int x, int y, int w, Runnable onEnter) {
        input(id, hint, false, x, y, w, onEnter);
        if (id.equals(focus) && !hidden(y, 17)) hintAt = new Hint(id, pool, x, y, w);
    }
    void digits(String id, int x, int y, int w, Runnable onEnter) {
        input(id, "0", false, x, y, w, onEnter);
        hit(x, y, w, 17, id, () -> { focus(id, texts.getOrDefault(id, ""), false, onEnter); digits = true; });
    }
    /** the number typed in such a field, 0 when there is none */
    int number(String id) { String t = texts.getOrDefault(id, ""); return t.matches("\\d{1,8}") ? Integer.parseInt(t) : 0; }

    // ---------- hints under the field being typed in

    private record Hint(String id, List<String> pool, int x, int y, int w) {}
    private Hint hintAt;
    private String hintFor = "";
    private List<String> hintPool, hints = List.of();

    private List<String> hints(Hint h) {
        String k = Names.key(text);
        if (k.equals(hintFor) && h.pool == hintPool) return hints;
        hintFor = k; hintPool = h.pool;
        List<String> start = new ArrayList<>(), inside = new ArrayList<>();
        if (!k.isEmpty()) for (String n : h.pool) {
            String nk = Names.key(n);
            if (nk.equals(k)) { start.clear(); inside.clear(); break; } // typed in full
            if (nk.startsWith(k)) start.add(n); else if (nk.contains(k)) inside.add(n);
        }
        start.addAll(inside);
        return hints = List.copyOf(start.subList(0, Math.min(6, start.size())));
    }

    // ---------- a list to choose from, over everything else

    record Option(String label, boolean strong, Runnable run) {}
    private String pickTitle;
    private List<Option> picker;
    private int pickAt;
    void pick(String title, List<Option> options) { pickTitle = title; picker = options; pickAt = 0; }

    private void overlays() {
        g.pose().pushPose();
        g.pose().translate(0, 0, 300); // above item icons
        if (picker != null) {
            hits.clear();
            hit(0, 0, width, height, () -> picker = null);
            rect(0, 0, width, height, 0x90000000);
            int rows = Math.min(picker.size(), Math.max(3, (height - 60) / 14)), w = width(pickTitle) + 16;
            for (Option o : picker) w = Math.max(w, width(o.label) + 24);
            w = Math.min(w, width - 20);
            pickAt = Math.max(0, Math.min(pickAt, picker.size() - rows));
            int x = (width - w) / 2, h = rows * 14 + 20, y = (height - h) / 2;
            box(x, y, w, h, card, GOLD);
            hit(x, y, w, h, () -> {});
            text(fit(pickTitle, w - 12), x + 6, y + 5, mut);
            for (int k = 0; k < rows; k++) {
                Option o = picker.get(pickAt + k);
                int oy = y + 17 + k * 14;
                if (over(x + 2, oy, w - 4, 14)) rect(x + 2, oy, w - 4, 14, soft);
                text(fit(o.label, w - 16), x + 8, oy + 3, o.strong ? ink : mut);
                hit(x + 2, oy, w - 4, 14, o.label, () -> { click(); picker = null; o.run.run(); });
            }
            if (picker.size() > rows) {
                int bh = Math.max(8, rows * 14 * rows / picker.size()), by = y + 17 + (rows * 14 - bh) * pickAt / (picker.size() - rows);
                rect(x + w - 4, by, 2, bh, mut);
            }
        } else if (hintAt != null) {
            Hint a = hintAt;
            List<String> list = hints(a);
            int h = list.size() * 13 + 2, y = a.y + 17 + h > height ? a.y - h : a.y + 17;
            if (!list.isEmpty()) box(a.x, y, a.w, h, card, GOLD);
            for (int k = 0; k < list.size(); k++) {
                String n = list.get(k);
                int oy = y + 1 + k * 13;
                if (over(a.x + 1, oy, a.w - 2, 13)) rect(a.x + 1, oy, a.w - 2, 13, soft);
                text(fit(n, a.w - 8), a.x + 4, oy + 3, ink);
                hit(a.x + 1, oy, a.w - 2, 13, n, () -> { click(); texts.put(a.id, n); });
            }
        }
        g.pose().popPose();
    }

    // ---------- buttons that ask once more, and rows of buttons that wrap

    private String armed = "";
    private long armedUntil;
    private boolean armed(String id) { return armed.equals(id) && System.currentTimeMillis() < armedUntil; }
    int confirmWidth(String id, String label, String sure) { return buttonWidth(armed(id) ? sure : label); }
    int confirm(String id, String label, String sure, int x, int y, Look look, boolean enabled, Runnable run) {
        boolean on = armed(id);
        return button(on ? sure : label, x, y, on ? Look.DANGER : look, enabled, () -> {
            if (on) { armed = ""; run.run(); } else { armed = id; armedUntil = System.currentTimeMillis() + 4000; }
        });
    }

    /** Places pieces side by side and starts a new line when one does not fit. */
    static final class Flow {
        private final int left, right, step;
        private int next;
        int x, y;
        Flow(int x, int y, int w, int step) { left = next = x; right = x + w; this.y = y; this.step = step; }
        Flow place(int w) {
            if (next + w > right && next > left) { next = left; y += step; }
            x = next; next += w + 4;
            return this;
        }
    }
    private static boolean blink() { return System.currentTimeMillis() / 400 % 2 == 0; }

    // ---------- pictures: the game's own item, else the admin's picture, else the site's coloured block

    void icon(String name, int x, int y, int size) {
        if (hidden(y, size)) return;
        ItemStack st = Names.item(name);
        if (!st.isEmpty()) { icon(st, x, y, size); return; }
        ResourceLocation pic = Store.get().icon(name);
        if (pic != null) { RenderSystem.enableBlend(); g.blit(pic, x, y, size, size, 0, 0, 1, 1, 1, 1); return; }
        int c = Names.color(name), e = Math.max(1, size / 8);
        box(x, y, size, size, c, line);
        rect(x + 1, y + 1, size - 2, e, 0x40FFFFFF); rect(x + 1, y + size - 1 - e, size - 2, e, 0x40000000);
        rect(x + size / 4, y + size / 3, e, e, 0x30000000); rect(x + size * 5 / 8, y + size / 2, e, e, 0x30FFFFFF);
    }

    void icon(ItemStack st, int x, int y, int size) {
        if (hidden(y, size)) return;
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(size / 16f, size / 16f, 1);
        g.enableScissor(x - 1, y - 1, x + size + 1, y + size + 1); // some blocks are bigger than their place
        g.renderItem(st, 0, 0);
        g.disableScissor();
        g.pose().popPose();
    }
    /** a slot of the game's own windows with a thing in it; `name` "" is empty, `count` "" says nothing */
    void slot(String name, String count, int x, int y, int size) {
        rect(x, y, size, size, 0xFF8B8B8B);
        rect(x, y, size, 1, 0xFF373737); rect(x, y, 1, size, 0xFF373737);
        rect(x, y + size - 1, size, 1, WHITE); rect(x + size - 1, y, 1, size, WHITE);
        if (name.isEmpty()) return;
        icon(name, x + 2, y + 2, size - 4);
        tip(x, y, size, size, name);
        if (count.isEmpty() || hidden(y, size)) return;
        g.pose().pushPose();
        g.pose().translate(0, 0, 200); // above the item
        g.drawString(font, count, x + size - 1 - width(count), y + size - 9, WHITE, true);
        g.pose().popPose();
    }
    void arrow(int x, int y, int color) {
        rect(x, y + 3, 12, 3, color);
        for (int k = 0; k < 5; k++) rect(x + 12 + k, y + k, 1, 9 - 2 * k, color);
    }

    /** the player's real face when they are online, else the first letter as on the site */
    void face(String name, int x, int y, int size) {
        tip(x, y, size, size, name);
        if (hidden(y, size)) return;
        var net = Minecraft.getInstance().getConnection();
        var info = net == null ? null : net.getPlayerInfo(name);
        if (info != null) { PlayerFaceRenderer.draw(g, info.getSkinLocation(), x, y, size); return; }
        rect(x, y, size, size, Names.player(name));
        String l = name.isBlank() ? "?" : name.trim().substring(0, 1).toUpperCase();
        float k = size >= 16 ? size / 12f : 1;
        big(l, x + Math.round((size - width(l) * k + 1) / 2), y + Math.round((size - 7 * k) / 2), k, WHITE, false);
    }

    // ---------- input

    void click() { Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1)); }
    boolean typing() { return focus != null; }
    /** take the number typed, if any, and leave the field */
    void blur() {
        IntConsumer c = commit; String t = text; boolean n = numeric && focus != null;
        focus = null; commit = null; enter = null;
        if (n && c != null && !t.isEmpty()) c.accept(Integer.parseInt(t));
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        blur();
        if (button == 0) for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (x >= h.x1 && x < h.x2 && y >= h.y1 && y < h.y2) { h.run.run(); return true; }
        }
        return true;
    }

    @Override public boolean mouseScrolled(double x, double y, double delta) {
        if (picker == null) return false;
        pickAt -= (int) Math.signum(delta) * 2;
        return true;
    }

    @Override public boolean charTyped(char c, int mods) {
        if (focus == null) return false;
        if (numeric || digits ? c >= '0' && c <= '9' && text.length() < 7 : c >= ' ' && c != 127 && text.length() < 200) put(text + c);
        return true;
    }
    private void put(String s) { text = s; if (!numeric) texts.put(focus, s); }

    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (picker != null && key == GLFW.GLFW_KEY_ESCAPE) { picker = null; return true; }
        if (focus == null) return super.keyPressed(key, scan, mods);
        if (key == GLFW.GLFW_KEY_ESCAPE) { commit = null; blur(); }
        else if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) { Runnable e = enter; blur(); if (e != null) e.run(); }
        else if (key == GLFW.GLFW_KEY_TAB) { if (hintAt != null && !hints.isEmpty()) texts.put(focus, hints.get(0)); blur(); }
        else if (key == GLFW.GLFW_KEY_BACKSPACE && !text.isEmpty()) put(hasControlDown() ? "" : text.substring(0, text.length() - 1));
        else if (Screen.isPaste(key)) {
            String p = Minecraft.getInstance().keyboardHandler.getClipboard().replaceAll(numeric || digits ? "\\D" : "\\p{Cntrl}", "");
            String s = text + p;
            put(s.substring(0, Math.min(s.length(), numeric || digits ? 7 : 200)));
        }
        return true;
    }
}
