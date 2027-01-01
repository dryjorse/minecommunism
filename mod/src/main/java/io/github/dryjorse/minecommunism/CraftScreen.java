package io.github.dryjorse.minecommunism;

import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** A build's crafting step by step: what to make, where, how it lies and what of it the player already has. */
abstract class CraftScreen extends ManageScreen {
    /** the build whose steps are shown, "" when none; and the key of the step looked at, "" for the first one left */
    private static String craftOf = "", chosen = "";

    CraftScreen(Component title) { super(title); }

    /** Another build or list was opened meanwhile: its steps are closed. */
    boolean crafting() {
        if (!craftOf.equals(buildId)) craftOf = "";
        return !craftOf.isEmpty();
    }
    abstract void toTop();

    // ---------- a thing that can be made in several ways

    /** the build and the thing whose ways are shown, "" when none */
    private static String choosingOf = "", thing = "";
    private static List<Model.Variant> variants = List.of();

    boolean choosing() {
        if (!choosingOf.equals(buildId)) choosingOf = "";
        return !choosingOf.isEmpty();
    }
    boolean chooses(Model.Build b) { return !b.off && (manages(b) || b.members.contains(s.me.id)); }

    void openVariants(Model.Build b, String name) {
        run("GET", "/api/builds/" + b.id + "/variants", Map.of("name", name), r -> null, r -> {
            if (r.variants == null || !b.id.equals(buildId)) return;
            variants = r.variants; thing = name; choosingOf = b.id; toTop();
        });
    }

    int choose(Model.Build b, int x, int y, int cw) {
        button("← Назад", x, y, Look.GHOST, true, () -> { choosingOf = ""; toTop(); });
        y += BTN_H + 6;
        long need = variants.get(0).need;
        y = card(x, y, cw, line, y1 -> {
            slot(thing, "", x + 10, y1, 28);
            int yy = wrapBig(thing, x + 46, y1 + 2, cw - 56) + 2;
            text("Нужно " + ChecklistScreen.stacks(need), x + 46, yy, mut);
            yy = Math.max(yy + 12, y1 + 32);
            return wrap(manages(b) && !b.own && !b.colonyId.isEmpty() ? "Выбор запомнится для этой постройки и для новых построек колонии." : "Выбор запомнится для этой постройки.", x + 10, yy, cw - 20, mut);
        }) + 6;
        for (Model.Variant v : variants) y = variant(b, v, x, y, cw) + 6;
        return y;
    }

    private int variant(Model.Build b, Model.Variant v, int x, int y, int cw) {
        Model.Step st = new Model.Step();
        st.name = thing; st.out = Math.max(1, v.out); st.made = st.out; st.from = v.from; st.layout = v.layout;
        String at = v.layout == null || v.layout.at == null ? "" : v.layout.at;
        return card(x, y, cw, v.now ? ok : v.easy ? GOLD : line, y1 -> {
            int cx = x + 10, iw = cw - 20, yy = y1;
            String act = v.now ? "✔ Делаем так" : "Выбрать";
            int aw = v.now ? width(act) : buttonWidth(act);
            if (v.now) text(act, cx + iw - aw, yy + 4, ok);
            else button(act, cx + iw - aw, yy, v.easy ? Look.GO : Look.PLAIN, !working && v.busy.isEmpty(), () -> take(b, v));
            int tx = cx;
            if (v.easy) { text("Проще всего", tx, yy + 4, mid); tx += width("Проще всего") + 6; }
            textFit((v.easy ? "· " : "") + place(at), tx, yy + 4, cx + iw - aw - 6 - tx, mut);
            yy += BTN_H + 5;
            int rw = recipeWidth(st, at, Math.min(iw, 180)), from = yy;
            boolean beside = iw - rw - 14 >= 130;
            int end = recipe(st, at, st.out, cx, yy, Math.min(iw, 180)), lx = beside ? cx + rw + 14 : cx, lw = beside ? iw - rw - 14 : iw;
            yy = beside ? from : end + 6;
            text("Добыть:", lx, yy, mut);
            yy += 11;
            for (Model.Raw a : v.raw) {
                int has = have(a.name);
                rect(lx, yy, lw, 20, row);
                icon(a.name, lx + 2, yy + 2, 16);
                String num = ChecklistScreen.stacks(a.qty);
                text(num, lx + lw - 4 - width(num), yy + 2, has + a.stock >= a.qty ? ok : ink);
                textFit(a.name, lx + 22, yy + 2, lw - 32 - width(num), ink);
                List<String> more = new ArrayList<>();
                if (has > 0) more.add("у вас " + has);
                if (a.stock > 0) more.add("на складе " + a.stock);
                if (a.way != null) more.add(ChecklistScreen.who(a.way));
                textFit(String.join(" · ", more), lx + 22, yy + 11, lw - 26, a.way != null && a.way.kind.equals("gather") ? ok : mut);
                yy += 22;
            }
            yy = Math.max(yy, end + 4);
            if (!v.busy.isEmpty()) yy = wrap("Нынешнее сырьё добывает " + v.busy + ". Сменить рецепт может владелец постройки.", cx, yy, iw, mid) + 2;
            else if (!v.loses.isEmpty()) yy = wrap("Уже собранное станет не нужно: " + v.loses.stream().map(a -> a.name + " " + a.qty).collect(java.util.stream.Collectors.joining(", ")) + ".", cx, yy, iw, mid) + 2;
            return yy - 2;
        });
    }
    private void take(Model.Build b, Model.Variant v) {
        run("POST", "/api/builds/" + b.id + "/variants", Map.of("name", thing, "id", v.id), r -> thing + ": сырьё пересчитано", r -> { choosingOf = ""; toTop(); });
    }
    private static String place(String at) { return switch (at) { case "table" -> "Верстак"; case "furnace" -> "Печь"; case "stonecutter" -> "Камнерез"; case "cutter" -> "Резак архитектора"; default -> "Рецепт из списка"; }; }

    /** need: how many are still to be made for the steps that are left. by: who made it, null when nobody said. */
    private record Stage(Model.Step step, long need, int have, boolean done, String by) {
        boolean ready() { return !done && have >= need; }
    }

    /** The steps from raw things to the goals. What went into a finished step is not needed any more. */
    private List<Stage> stages(Model.Build b) {
        List<Stage> out = new ArrayList<>();
        if (b.craft == null || b.craft.steps == null) return out;
        Map<String, Long> gone = new HashMap<>();
        for (Model.Step st : b.craft.steps) { // each comes after everything it is used for
            String k = Names.key(st.name);
            Model.Mark m = b.steps == null ? null : b.steps.get(k);
            long need = Math.max(0, st.qty - gone.getOrDefault(k, 0L));
            boolean marked = m != null && m.n >= st.qty;
            boolean goal = !b.led() && b.goals.stream().anyMatch(q -> Names.key(q.name).equals(k) && q.made >= q.qty && q.qty >= st.qty);
            boolean done = marked || goal || need == 0;
            if (done) for (Model.Amount a : st.from) gone.merge(Names.key(a.name), (long) a.qty, Long::sum);
            out.add(new Stage(st, need, have(st.name), done, marked ? Objects.requireNonNullElse(m.by, "") : null));
        }
        Collections.reverse(out);
        return out;
    }

    /** How many of a thing the player carries. A decorated block counts only with the same materials. */
    private static int have(String name) {
        var player = Minecraft.getInstance().player;
        ItemStack want = Names.item(name);
        if (player == null || want.isEmpty()) return 0;
        var inside = want.getTagElement("textureData");
        int n = 0;
        for (int k = 0; k < player.getInventory().getContainerSize(); k++) {
            ItemStack s = player.getInventory().getItem(k);
            if (s.is(want.getItem()) && Objects.equals(inside, s.getTagElement("textureData"))) n += s.getCount();
        }
        return n;
    }

    // ---------- the way in, on the build's page

    int craftLink(Model.Build b, boolean gathered, int x, int y, int cw) {
        List<Stage> all = stages(b);
        if (all.isEmpty()) return y;
        long done = all.stream().filter(Stage::done).count();
        int end = button("Крафт по шагам", x, y, gathered && done < all.size() ? Look.GO : Look.PLAIN, true, () -> { craftOf = b.id; chosen = ""; toTop(); });
        textFit(done == all.size() ? "всё скрафчено" : "сделано " + done + " из " + all.size() + (gathered ? " · сырьё собрано, можно крафтить" : ""), end + 6, y + 4, x + cw - end - 6, done == all.size() ? ok : mut);
        return y + BTN_H + 3;
    }

    // ---------- the page

    /** top, bottom: of the visible part; the step stays in sight while the list goes by. */
    int craft(Model.Build b, int x, int y, int cw, int top, int bottom) {
        button("← К постройке", x, y, Look.GHOST, true, () -> { craftOf = ""; toTop(); });
        List<Stage> all = stages(b);
        int bx = x + buttonWidth("← К постройке") + 8;
        long done = all.stream().filter(Stage::done).count();
        String of = done + " из " + all.size();
        textFit(b.name, bx, y + 4, x + cw - bx - width(of) - 6, ink);
        text(of, x + cw - width(of), y + 4, done == all.size() ? ok : mut);
        y += BTN_H + 4;
        bar(x, y, cw, 6, all.isEmpty() ? 1 : (double) done / all.size());
        y += 12;
        if (all.isEmpty()) return card(x, y, cw, line, y1 -> wrap("Крафтить больше нечего.", x + 10, y1, cw - 20, mut));
        Stage at = all.stream().filter(q -> Names.key(q.step.name).equals(chosen)).findFirst()
                .orElseGet(() -> all.stream().filter(q -> !q.done).findFirst().orElse(all.get(all.size() - 1)));
        int y0 = y;
        if (cw < 340) { int end = page(b, all, at, x, y0, cw) + 8; return list(all, at, x, end, cw); }
        int lw = 150, px = x + lw + 8, pw = cw - lw - 8;
        boolean was = dry;
        dry = true;
        int listEnd = list(all, at, x, y0, lw), high = page(b, all, at, px, y0, pw) - y0;
        dry = was;
        list(all, at, x, y0, lw);
        int py = Math.max(y0, Math.min(Math.min(top + 6, bottom - 6 - high), listEnd - high));
        return Math.max(listEnd, page(b, all, at, px, py, pw));
    }

    private int list(List<Stage> all, Stage at, int x, int y, int cw) {
        return card(x, y, cw, line, y1 -> {
            int yy = y1 - 3;
            for (int k = 0; k < all.size(); k++) {
                Stage q = all.get(k);
                boolean on = q.step == at.step;
                int c = q.done ? ok : q.ready() ? GOLD : no;
                rect(x + 4, yy, cw - 8, 24, on ? soft : over(x + 4, yy, cw - 8, 24) ? row : 0);
                rect(x + 4, yy, 2, 24, c);
                icon(q.step.name, x + 10, yy + 4, 16);
                textFit(k + 1 + ". " + q.step.name, x + 30, yy + 3, cw - 38, q.done ? mut : ink);
                textFit(q.done ? "✔ " + (q.by == null || q.by.isEmpty() ? "готово" : nick(q.by)) : q.ready() ? "есть у вас" : q.need + " шт.", x + 30, yy + 13, cw - 38, q.done || q.ready() ? ok : mut);
                hit(x + 4, yy, cw - 8, 24, q.step.name, () -> { click(); chosen = Names.key(q.step.name); });
                yy += 25;
            }
            return yy - 4;
        });
    }
    private String nick(String id) { Model.Player p = playerById.get(id); return p == null ? "" : p.name; }

    private static ItemStack block(String id) { return new ItemStack(BuiltInRegistries.ITEM.get(new ResourceLocation(id))); }

    private int page(Model.Build b, List<Stage> all, Stage q, int x, int y, int cw) {
        Model.Step st = q.step;
        int n = all.indexOf(q), out = Math.max(1, st.out);
        // what is left to make once the things at hand are counted; for a finished step, all of it
        long left = q.done || q.ready() ? Math.max(q.need, 1) : q.need - q.have, total = Math.max(1, st.made / out), crafts = (left + out - 1) / out;
        if (q.done && q.need == 0) crafts = total;
        final long times = crafts;
        String at = st.layout == null || st.layout.at == null ? "" : st.layout.at;
        return card(x, y, cw, q.done ? ok : q.ready() ? GOLD : line, y1 -> {
            int cx = x + 10, iw = cw - 20, yy = y1;
            button("‹", cx, yy, 16, Look.PLAIN, n > 0, () -> chosen = Names.key(all.get(n - 1).step.name));
            String no = "Шаг " + (n + 1) + " из " + all.size();
            text(no, cx + 21, yy + 4, mut);
            button("›", cx + 26 + width(no), yy, 16, Look.PLAIN, n < all.size() - 1, () -> chosen = Names.key(all.get(n + 1).step.name));
            String where = place(at);
            int ww = width(where) + 26, wx = cx + iw - ww;
            box(wx, yy - 1, ww, 18, soft, line);
            icon(block(switch (at) { case "table" -> "crafting_table"; case "furnace" -> "furnace"; case "stonecutter" -> "stonecutter"; case "cutter" -> "domum_ornamentum:architectscutter"; default -> "knowledge_book"; }), wx + 2, yy, 16);
            text(where, wx + 21, yy + 4, ink);
            yy = wrapBig(st.name, cx, yy + 22, iw) + 4;

            // what to do with the step stands beside the recipe when there is room, else at the end
            boolean may = !b.off && (manages(b) || b.members.contains(s.me.id)) && (!q.done || q.by != null || q.need > 0);
            String act = q.done ? "Снять отметку" : "Сделано";
            int aw = buttonWidth(act);
            boolean beside = iw - recipeWidth(st, at, iw) >= aw + 8;
            int from = yy;
            yy = recipe(st, at, out, cx, yy, iw);
            if (may && beside) button(act, cx + iw - aw, (from + yy - BTN_H) / 2, q.done ? Look.GHOST : q.ready() ? Look.GO : Look.PLAIN, !working, () -> mark(b, st, !q.done));
            yy += 6;
            if (st.variants > 1 && !q.done && chooses(b)) { button("Сделать из другого", cx, yy, Look.PLAIN, !working, () -> openVariants(b, st.name)); yy += BTN_H + 5; }
            String much = times + " " + ChecklistScreen.plural(times, "раз", "раза", "раз") + " по " + out + " = " + ChecklistScreen.stacks(times * out);
            yy = wrap((q.done || q.ready() ? "Всего: " : q.have > 0 ? "Осталось: " : "Сделать: ") + much, cx, yy, iw, ink) + 3;

            for (Model.Amount a : st.from) {
                long need = a.qty / total * times;
                int has = have(a.name), stock = b.inStock(a.name);
                Stage before = all.stream().filter(z -> Names.key(z.step.name).equals(Names.key(a.name))).findFirst().orElse(null);
                rect(cx, yy, iw, 20, before != null && over(cx, yy, iw, 20) ? soft : row);
                icon(a.name, cx + 2, yy + 2, 16);
                String num = (q.done ? "" : has + " / ") + need;
                int right = cx + iw - 4 - width(num);
                text(num, right, yy + 6, q.done ? mut : has >= need ? ok : mid);
                String more = stock > 0 && !q.done ? "на складе " + stock : before != null && !before.done && !q.done && has < need ? "сначала шаг " + (all.indexOf(before) + 1) : "";
                textFit(a.name, cx + 22, more.isEmpty() ? yy + 6 : yy + 2, right - cx - 28, ink);
                if (!more.isEmpty()) textFit(more, cx + 22, yy + 11, right - cx - 28, mut);
                if (before != null) hit(cx, yy, iw, 20, () -> { click(); chosen = Names.key(a.name); });
                yy += 22;
            }
            yy += 3;
            if (q.done) yy = wrap(q.by == null || q.by.isEmpty() ? q.need == 0 && q.by == null ? "Уже не нужно: ушло в следующие шаги." : "Сделано." : "Сделал(а): " + nick(q.by), cx, yy, iw, ok) + 3;
            else {
                text("У вас есть", cx, yy, mut);
                String h = q.have + " из " + q.need;
                text(h, cx + iw - width(h), yy, q.ready() ? ok : mid);
                bar(cx, yy + 10, iw, 6, (double) q.have / q.need);
                yy += 19;
                Model.Mark m = b.steps == null ? null : b.steps.get(Names.key(st.name));
                if (m != null) yy = wrap("Раньше сделали " + m.n + ", но теперь нужно " + st.qty + ".", cx, yy, iw, mid) + 2;
                if (q.ready()) yy = wrap("Хватает. Нажмите «Сделано», чтобы это увидели остальные.", cx, yy, iw, ok) + 2;
            }
            if (!may || beside) return yy - 3;
            button(act, cx, yy, q.done ? Look.GHOST : q.ready() ? Look.GO : Look.PLAIN, !working, () -> mark(b, st, !q.done));
            return yy + BTN_H;
        });
    }
    private int wrapBig(String name, int x, int y, int w) {
        if (width(name) * 1.3f <= w) { big(name, x, y, 1.3f, ink, false); return y + 12; }
        return wrap(name, x, y, w, ink);
    }

    private void mark(Model.Build b, Model.Step st, boolean done) {
        run("PATCH", "/api/builds/" + b.id + "/steps", Map.of("name", st.name, "done", done), r -> st.name + (done ? ": сделано" : ": отметка снята"), r -> chosen = done ? "" : Names.key(st.name));
    }

    private static final int CELL = 20, RESULT = 28;
    private static List<String> cells(Model.Step st) { return st.layout == null || st.layout.cells == null ? List.of() : st.layout.cells; }
    private static boolean drawn(Model.Step st, String at) { return (at.equals("table") || at.equals("furnace")) && !cells(st).isEmpty(); }
    private static int columns(Model.Step st, int w) { return Math.max(1, Math.min(st.from.size(), (w - 60) / CELL)); }
    private static int recipeWidth(Model.Step st, String at, int w) { return (drawn(st, at) ? 3 : columns(st, w)) * CELL + 33 + RESULT; }

    /** The things as they lie in the game's window, the arrow and what comes out. */
    private int recipe(Model.Step st, String at, int out, int x, int y, int w) {
        final int c = CELL, big = RESULT;
        List<String> cells = cells(st);
        int left, high; // of what goes in
        if (drawn(st, at) && at.equals("table")) {
            int cols = Math.max(1, st.layout.width), rows = (cells.size() + cols - 1) / cols, dx = (3 - cols) / 2, dy = (3 - rows) / 2;
            for (int k = 0; k < 9; k++) {
                int cx = k % 3 - dx, cy = k / 3 - dy, i = cy * cols + cx;
                slot(cx >= 0 && cx < cols && cy >= 0 && i < cells.size() ? cells.get(i) : "", "", x + k % 3 * c, y + k / 3 * c, c);
            }
            left = high = 3 * c;
        } else if (drawn(st, at)) {
            slot(cells.get(0), "", x + c, y, c);
            for (int k = 0; k < 3; k++) { rect(x + c + 5 + k * 4, y + c + 5 - k % 2 * 2, 2, 7 + k % 2 * 2, 0xFFE8772E); rect(x + c + 5 + k * 4, y + c + 8, 2, 4, GOLD); }
            slot("", "", x + c, y + 2 * c - 5, c);
            icon(block("coal"), x + c + 2, y + 2 * c - 3, c - 4);
            tip(x + c, y + 2 * c - 5, c, c, "Любое топливо");
            left = high = 3 * c;
        } else { // one after another, with how many go into one craft
            int cols = columns(st, w);
            long total = Math.max(1, st.made / out);
            for (int k = 0; k < st.from.size(); k++) {
                Model.Amount a = st.from.get(k);
                long one = a.qty / total;
                slot(a.name, one > 1 ? String.valueOf(one) : "", x + k % cols * c, y + k / cols * c, c);
            }
            left = cols * c; high = Math.max(big, (st.from.size() + cols - 1) / cols * c);
        }
        int my = y + high / 2;
        arrow(x + left + 8, my - 4, mut);
        slot(st.name, out > 1 ? String.valueOf(out) : "", x + left + 33, my - big / 2, big);
        return y + high;
    }
}
