package io.github.dryjorse.minecommunism;

import net.minecraft.Util;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.IntConsumer;

/** The site's «Мои задания» and «Постройки» inside the game. */
public class ChecklistScreen extends ManageScreen {
    static final int STACK = 64;
    enum Tab { MY("Мои задания"), BUILDS("Постройки"), CRAFTS("Крафты"), PLAYERS("Игроки"); final String label; Tab(String l) { label = l; } }

    // where the player was is remembered between openings
    private static Tab tab = Tab.MY;
    private static final Map<String, Boolean> toggled = new HashMap<>();

    private final KeyMapping key;
    private int x0, y0, w, h, headH;
    private double scroll;
    private int contentH;
    private Model.State indexed;

    public ChecklistScreen(KeyMapping key) {
        super(Component.literal("Чек-лист построек"));
        this.key = key;
        theme(MineCommunism.DARK.get());
        store.opened(m -> say(m, true, null));
    }

    @Override protected void init() {
        w = Math.min(width - 12, 460);
        h = Math.min(height - 12, 420);
        x0 = (width - w) / 2; y0 = (height - h) / 2;
    }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void removed() { blur(); store.closed(); }

    /** for automatic screenshots */
    public void show(String build, double scrollTo) { tab = build == null ? Tab.MY : Tab.BUILDS; buildId = build == null ? "" : build; scroll = scrollTo; }
    public void tab(String name) { tab = Tab.valueOf(name); buildId = ""; scroll = 0; }
    public void open(String toggleKey) { toggled.put(toggleKey, true); }

    // ---------- frame

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partial) {
        renderBackground(graphics);
        begin(graphics, mouseX, mouseY);
        s = store.state();
        if (s != null && s != indexed) index();
        rect(x0 - 2, y0 - 2, w + 4, h + 4, line);
        rect(x0, y0, w, h, bg);
        header();
        int top = y0 + headH, bottom = y0 + h, x = x0 + 8, cw = w - 22;
        clip(x0, top, x0 + w, bottom);
        scroll = Mth.clamp(scroll, 0, Math.max(0, contentH - (bottom - top)));
        int y = top + 8 - (int) scroll, end;
        if (s == null) end = signIn(x, y, cw);
        else if (tab == Tab.MY) end = my(x, y, cw);
        else if (tab == Tab.CRAFTS) end = crafts(x, y, cw);
        else if (tab == Tab.PLAYERS) end = players(x, y, cw);
        else {
            Model.Build b = buildById.get(buildId);
            end = b == null ? builds(x, y, cw) : build(b, x, y, cw);
        }
        contentH = end + 8 - y + 8;
        unclip();
        int view = bottom - top;
        if (contentH > view) {
            int bh = Math.max(16, view * view / contentH), by = top + (int) ((view - bh) * scroll / (contentH - view));
            rect(x0 + w - 8, top, 8, view, soft);
            box(x0 + w - 8, by, 8, bh, btn, line);
            hit(x0 + w - 8, top, 8, view, () -> scrollTo(my));
        }
        toast(x0 + 10, bottom - 28, w - 20);
        end(mouseX, mouseY);
    }

    @Override void leaveBuild(String id) { tab = Tab.BUILDS; buildId = id; scroll = 0; }

    private void index() {
        indexed = s;
        playerById.clear(); buildById.clear();
        for (Model.Player p : s.players) playerById.put(p.id, p);
        for (Model.Build b : s.builds) buildById.put(b.id, b);
        reindex();
    }

    private void header() {
        int lh = 14, tabsY = y0 + 25;
        headH = 25 + lh + 8;
        rect(x0, y0, w, headH, grass);
        big("ЧЕК-ЛИСТ ПОСТРОЕК", x0 + 8, y0 + 8, 1.4f, WHITE, true);
        int x = x0 + w - 6;
        x -= 16;
        String close = "×";
        button(close, x, y0 + 5, 16, Look.PLAIN, true, this::onClose);
        x -= 18;
        boolean dark = MineCommunism.DARK.get();
        button(dark ? "☀" : "☾", x, y0 + 5, 16, Look.PLAIN, true, () -> { MineCommunism.DARK.set(!dark); theme(!dark); });
        tip(x, y0 + 5, 16, BTN_H, dark ? "Светлое окно" : "Тёмное окно");
        int sw = buttonWidth("Сайт");
        x -= sw + 2;
        button("Сайт", x, y0 + 5, Look.PLAIN, true, () -> ConfirmLinkScreen.confirmLinkNow(store.site(), this, true));
        boolean on = store.online();
        x -= 12;
        box(x, y0 + 9, 7, 7, on ? 0xFF7CF05A : GOLD, 0x80000000);
        tip(x - 2, y0 + 6, 11, 13, on ? "Обновляется вживую" : "Подключаюсь к сайту");
        int tx = x0 + 8;
        for (Tab t : Tab.values()) {
            int tw = width(t.label) + 16;
            boolean active = s != null && t == tab;
            rect(tx, tabsY, tw, lh, active ? line : 0x66000000);
            rect(tx + 1, tabsY + 1, tw - 2, lh - 1, active ? bg : over(tx, tabsY, tw, lh) && s != null ? grass : grass2);
            text(t.label, tx + 8, tabsY + 4, active ? ink : WHITE);
            if (s != null) hit(tx, tabsY, tw, lh, () -> { click(); tab = t; buildId = ""; scroll = 0; });
            tx += tw + 3;
        }
        // the strip of grass and dirt under the header
        int dy = tabsY + lh;
        for (int i = 0; i < w; i += 4) {
            int cw = Math.min(4, w - i);
            rect(x0 + i, dy, cw, 4, i / 4 % 2 == 0 ? DIRT : DIRT2);
            rect(x0 + i, dy + 4, cw, 4, i / 4 % 2 == 0 ? DIRT3 : DIRT);
            if (i / 4 % 5 != 3) rect(x0 + i, dy, cw, 3, i / 4 % 5 == 4 ? grass2 : grass);
        }
    }

    // ---------- signing in

    private int signIn(int x, int y, int cw) {
        boolean busy = store.busy();
        return card(x, y, cw, line, y1 -> {
            int cx = x + 10, iw = Math.min(200, cw - 20), yy = y1;
            Store.Phase p = store.phase();
            String title = switch (p) {
                case CONNECTING -> "Подключаюсь" + ".".repeat((int) (Util.getMillis() / 500 % 4));
                case FAILED -> "Не получилось подключиться";
                case NEW -> "Привет, " + store.nick() + "!";
                case INVITE -> "Код приглашения";
                case PASSWORD -> "Вход с сайта";
                case RESET -> "Ник занят другим компьютером";
                case READY -> "";
            };
            big(title, cx, yy, 1.4f, ink, false);
            yy += 18;
            if (p == Store.Phase.CONNECTING) return wrap("Если сайт давно никто не открывал, он просыпается до минуты.", cx, yy, cw - 20, mut) + 2;
            if (!store.message().isEmpty()) yy = wrap(store.message(), cx, yy, cw - 20, p == Store.Phase.FAILED || p == Store.Phase.RESET ? ink : mid) + 4;
            switch (p) {
                case NEW -> {
                    yy = wrap("Вы заходите впервые. Ник закрепится за этим компьютером, пароль не нужен.", cx, yy, cw - 20, mut) + 4;
                    int bx = button("Начать", cx, yy, Look.GO, !busy, () -> store.login("", "", "", true));
                    button("У меня есть аккаунт на сайте", bx + 4, yy, Look.PLAIN, !busy, () -> { texts.put("account", ""); store.choosePassword(); });
                }
                case INVITE -> {
                    Runnable go = () -> store.login("", "", texts.getOrDefault("invite", ""), true);
                    input("invite", "Код от админа", false, cx, yy, iw, go);
                    button("Войти", cx + iw + 4, yy + 1, Look.GO, !busy, () -> { blur(); go.run(); });
                    yy += 2;
                }
                case PASSWORD -> {
                    texts.putIfAbsent("account", store.nick());
                    Runnable go = () -> { store.login(texts.getOrDefault("account", ""), texts.getOrDefault("password", ""), "", false); texts.remove("password"); };
                    text("Ник на сайте", cx, yy, mut); yy += 11;
                    input("account", "Ник на сайте", false, cx, yy, iw, () -> focus("password", texts.getOrDefault("password", ""), false, go)); yy += 21;
                    text("Пароль от сайта, нужен один раз", cx, yy, mut); yy += 11;
                    input("password", "Пароль", true, cx, yy, iw, go); yy += 21;
                    button(busy ? "Вхожу..." : "Войти", cx, yy, Look.GO, !busy, () -> { blur(); go.run(); });
                }
                default -> button("Попробовать снова", cx, yy, Look.GO, !busy, store::connect);
            }
            return yy + BTN_H;
        }) ;
    }

    // ---------- what the site calculates in src/lib/game.ts and useData.ts

    static String stacks(long n) {
        if (n < STACK) return Math.max(0, n) + " шт.";
        return n / STACK + " ст." + (n % STACK > 0 ? " + " + n % STACK : "");
    }
    static String plural(long n, String one, String few, String many) {
        long a = n % 10, b = n % 100;
        return a == 1 && b != 11 ? one : a >= 2 && a <= 4 && (b < 12 || b > 14) ? few : many;
    }
    static double progress(List<Model.Item> its) {
        long need = 0, got = 0;
        for (Model.Item i : its) { need += i.needed; got += i.got(); }
        return need == 0 ? 0 : (double) got / need;
    }
    static String pct(double p) { return Math.round(p * 100) + "%"; }
    static int left(List<Model.Item> its) { int n = 0; for (Model.Item i : its) if (!i.done) n += Math.max(0, i.needed - i.gathered); return n; }

    @Override String owner(Model.Item i) { return i.assignee != null && playerById.containsKey(i.assignee) ? i.assignee : ""; }
    private boolean mine(Model.Item i) { return s.me.id.equals(i.assignee); }

    /** Shares of the same resource in the same build are one task; the site keeps them apart. */
    private static List<List<Model.Item>> tasks(List<Model.Item> its) {
        Map<String, List<Model.Item>> m = new LinkedHashMap<>();
        for (Model.Item i : its) m.computeIfAbsent(i.buildId + "|" + Names.key(i.resource), k -> new ArrayList<>()).add(i);
        return new ArrayList<>(m.values());
    }
    /** A new total goes back over the shares: each is filled up to its need, the last one takes the rest. */
    private void setTogether(List<Model.Item> shares, int total) {
        int rest = Math.max(0, total);
        for (int k = 0; k < shares.size(); k++) {
            Model.Item i = shares.get(k);
            int v = k == shares.size() - 1 ? rest : Math.min(rest, i.needed);
            rest -= v;
            if (v != i.gathered) store.setGathered(i, v);
        }
    }

    private record Status(String label, int color) {}
    private Status status(boolean owned, boolean done, int need, int gathered) {
        if (!owned) return new Status("Свободно", no);
        if (done) return new Status("Сдано", ok);
        if (need > 0 && gathered >= need) return new Status("Собрано, сдать", mid);
        return gathered > 0 ? new Status("Собираю", mid) : new Status("Не начато", no);
    }

    // ---------- «Мои задания»

    private int my(int x, int y, int cw) {
        List<Model.Item> all = new ArrayList<>();
        List<Model.Item> tasks = activeItems();
        for (Model.Item i : tasks) if (mine(i)) all.add(i);
        List<String> order = s.builds.stream().map(b -> b.id).toList();
        all.sort(Comparator.<Model.Item>comparingInt(i -> order.indexOf(i.buildId)).thenComparingDouble(i -> i.created));
        List<List<Model.Item>> active = tasks(all.stream().filter(i -> !i.done).toList()), done = tasks(all.stream().filter(i -> i.done).toList());
        long free = tasks.stream().filter(i -> !i.done && owner(i).isEmpty()).count();
        double p = progress(all);

        y = card(x, y, cw, line, y1 -> {
            face(s.me.name, x + 10, y1, 28);
            int tx = x + 46, right = x + cw - 10;
            if (!all.isEmpty()) { int pw = Math.round(width(pct(p)) * 1.8f); big(pct(p), right - pw, y1 + 2, 1.8f, ink, false); right -= pw + 8; }
            big(fit(s.me.name, Math.round((right - tx) / 1.4f)), tx, y1, 1.4f, ink, false);
            textFit(all.isEmpty() ? "Пока заданий нет." : "Заданий: " + (active.size() + done.size()) + " · сдано " + done.size() + " · осталось добыть " + stacks(left(all)), tx, y1 + 14, right - tx, mut);
            if (!all.isEmpty()) bar(tx, y1 + 25, x + cw - 10 - tx, 7, p);
            return y1 + 32;
        }) + 8;
        for (Store.Sent c : store.colonies()) y = colonyCard(c, x, y, cw) + 8;

        if (!active.isEmpty()) y = card(x, y, cw, line, y1 -> taskList("Нужно добыть", active, all, x, y1, cw)) + 8;
        else {
            String title = all.isEmpty() ? "Заданий пока нет" : "Всё сдано!";
            String text = all.isEmpty() ? "Ресурсы распределит админ или владелец вашей колонии." : "Отличная работа.";
            String more = free > 0 ? " Можно взять свободные ресурсы в постройках: " + free + "." : "";
            y = card(x, y, cw, line, y1 -> {
                big(title, x + 10, y1, 1.4f, ink, false);
                return wrap(text + more, x + 10, y1 + 16, cw - 20, mut);
            }) + 8;
        }
        if (!done.isEmpty()) y = card(x, y, cw, line, y1 -> {
            int y2 = fold("my-done", "Сдано (" + done.size() + ")", x + 10, y1, cw - 20);
            return toggled.getOrDefault("my-done", false) ? taskRows("done", done, all, x, y2, cw) : y2;
        }) + 8;
        return y;
    }

    /** The player's own colony in MineColonies and what the site says about it. */
    private int colonyCard(Store.Sent c, int x, int y, int cw) {
        boolean linked = c.status.equals("linked");
        Model.Colony on = linked ? s.colonies.stream().filter(k -> k.linked && s.me.id.equals(k.owner) && k.name.equalsIgnoreCase(c.now.name())).findFirst().orElse(null) : null;
        String text = !c.error.isEmpty() ? c.error : switch (c.status) {
            case "linked" -> "Связана с сайтом, название и состав обновляются сами.";
            case "waiting" -> s.me.admin ? "Подтвердите её на сайте, вкладка «Колонии»." : "Ждёт подтверждения админа.";
            case "ignored" -> "Админ скрыл эту заявку.";
            default -> "Отправляю на сайт...";
        };
        return card(x, y, cw, linked ? line : mid, y1 -> {
            String count = c.now.members().size() + " " + plural(c.now.members().size(), "игрок", "игрока", "игроков");
            text(count, x + cw - 10 - width(count), y1, mut);
            textFit("Ваша колония: " + c.now.name(), x + 10, y1, cw - 28 - width(count), ink);
            int y2 = wrap(text, x + 10, y1 + 12, cw - 20, linked ? mut : mid);
            if (on != null && on.missing != null && !on.missing.isEmpty()) y2 = wrap("Ещё не заходили в мод или на сайт: " + String.join(", ", on.missing), x + 10, y2, cw - 20, mut);
            if (on != null && on.conflicts != null && !on.conflicts.isEmpty()) y2 = wrap("Уже в другой колонии на сайте: " + String.join(", ", on.conflicts), x + 10, y2, cw - 20, mid);
            return y2;
        });
    }

    @Override int fold(String id, String label, int x, int y, int cw) { return fold(id, label, false, x, y, cw); }
    private int fold(String id, String label, boolean open, int x, int y, int cw) {
        boolean on = toggled.getOrDefault(id, open);
        text((on ? "▼ " : "▶ ") + label, x, y + 2, over(x, y, cw, 13) ? ink : mut);
        hit(x, y, cw, 13, () -> { click(); toggled.put(id, !on); });
        return y + 13;
    }

    private int taskList(String title, List<List<Model.Item>> list, List<Model.Item> all, int x, int y, int cw) {
        big(title, x + 10, y, 1.4f, ink, false);
        return taskRows("todo", list, all, x, y + 17, cw);
    }
    /** Tasks under the name of their build. `all`: everything I have, handed in or not, for the percentage. */
    private int taskRows(String part, List<List<Model.Item>> list, List<Model.Item> all, int x, int y, int cw) {
        Map<String, List<List<Model.Item>>> byBuild = new LinkedHashMap<>();
        for (List<Model.Item> t : list) byBuild.computeIfAbsent(t.get(0).buildId, k -> new ArrayList<>()).add(t);
        for (var e : byBuild.entrySet()) {
            Model.Build b = buildById.get(e.getKey());
            int n = e.getValue().size(), top = y;
            String id = "tasks:" + part + ":" + e.getKey(), p = pct(progress(all.stream().filter(i -> i.buildId.equals(e.getKey())).toList()));
            String info = n + " " + plural(n, "ресурс", "ресурса", "ресурсов") + " · " + p;
            rect(x + 8, y, cw - 16, 14, soft);
            text(info, x + cw - 12 - width(info), y + 3, mut);
            y = fold(id, fit(b == null ? "" : b.name, cw - 50 - width(info)), true, x + 14, y + 1, cw - 28) + 3;
            if (toggled.getOrDefault(id, true)) for (var at : Places.split(e.getValue(), t -> t.get(0).resource, s.places)) {
                text(at.place().title(), x + 14, y + 2, mut);
                y += 13;
                for (List<Model.Item> t : at.list()) y = task(t, x + 12, y, cw - 20) + 4;
            }
            rect(x + 8, top, 2, y - top - 4, GOLD);
            y += 4;
        }
        return y - 8;
    }

    private int task(List<Model.Item> shares, int x, int y, int cw) {
        Model.Item first = shares.get(0);
        int need = shares.stream().mapToInt(i -> i.needed).sum(), have = shares.stream().mapToInt(i -> i.gathered).sum();
        boolean done = shares.stream().allMatch(i -> i.done);
        Status st = status(true, done, need, have);
        int hh = 43;
        box(x, y, cw, hh, row, soft);
        rect(x, y, 3, hh, st.color);
        icon(first.resource, x + 7, y + 4, 16);
        int sw = width(st.label);
        text(st.label, x + cw - 6 - sw, y + 5, st.color);
        int tx = x + 28;
        textFit(first.resource, tx, y + 4, x + cw - 14 - sw - tx, ink);
        textFit("нужно " + stacks(need), tx, y + 14, cw - 34, mut);
        int cy = y + 25, cx = counter("t:" + first.id, have, Integer.MAX_VALUE, x + 7, cy, v -> setTogether(shares, v));
        String of = "/ " + need;
        text(of, cx + 4, cy + 4, mut);
        cx += width(of) + 9;
        int end = x + cw - 6 - 13 - width("Сдано");
        if (!done) {
            if (cx + buttonWidth("+1 стак") < end) cx = button("+1 стак", cx, cy, Look.GHOST, true, () -> setTogether(shares, have + STACK)) + 3;
            if (have < need && cx + buttonWidth("Всё собрал") < end) button("Всё собрал", cx, cy, Look.GHOST, true, () -> setTogether(shares, need));
        }
        check("Сдано", done, end, cy, () -> { for (Model.Item i : shares) if (i.done == done) store.setDone(i, !done); });
        return y + hh;
    }

    // ---------- «Постройки»


    private String summary(Model.Build b, List<Model.Item> its) {
        long kinds = its.stream().map(i -> i.resource.trim().toLowerCase(Locale.ROOT)).distinct().count(), total = its.stream().mapToLong(i -> i.needed).sum(), st = Math.round(total / 64.0);
        long free = its.stream().filter(i -> owner(i).isEmpty()).count();
        Model.Colony c = colony(b.colonyId);
        return (c == null ? "Общая" : "Только " + c.name) + " · " + kinds + " " + plural(kinds, "ресурс", "ресурса", "ресурсов")
                + " · всего " + (total < 64 ? total + " шт." : "≈ " + st + " " + plural(st, "стак", "стака", "стаков")) + (free > 0 ? " · свободных долей " + free : "");
    }

    private int builds(int x, int y, int cw) {
        if (canCreate()) y = newBuild(x, y, cw) + 8;
        if (s.builds.isEmpty()) return card(x, y, cw, line, y1 -> {
            big("Построек пока нет", x + 10, y1, 1.4f, ink, false);
            return wrap(canCreate() ? "Создайте первую постройку выше." : "Их добавит админ или владелец вашей колонии.", x + 10, y1 + 16, cw - 20, mut);
        });
        List<Model.Build> sorted = s.builds.stream().sorted(Comparator.comparingDouble(q -> q.created)).toList(), off = sorted.stream().filter(b -> b.off).toList();
        y = buildCards(sorted.stream().filter(b -> !b.off).toList(), x, y, cw);
        if (off.isEmpty()) return y;
        y = fold("off-builds", "Неактивные (" + off.size() + ")", x + 2, y, cw - 4) + 6;
        return toggled.getOrDefault("off-builds", false) ? buildCards(off, x, y, cw) : y;
    }

    private int buildCards(List<Model.Build> list, int x, int y, int cw) {
        for (Model.Build b : list) {
            int top = y;
            List<Model.Item> its = itemsOf(b);
            boolean hot = over(x, top, cw, 48);
            y = card(x, y, cw, hot ? GOLD : line, y1 -> buildHead(b, its, x, y1, cw));
            hit(x, top, cw, y - top, () -> { click(); buildId = b.id; scroll = 0; });
            y += 8;
        }
        return y;
    }

    private int buildHead(Model.Build b, List<Model.Item> its, int x, int y, int cw) {
        double p = b.game != null ? b.game.progress / 100d : progress(its);
        int pw = Math.round(width(pct(p)) * 1.6f), tw = cw - 28 - pw;
        big(pct(p), x + cw - 10 - pw, y, 1.6f, ink, false);
        big(fit(b.name, Math.round(tw / 1.4f)), x + 10, y, 1.4f, ink, false);
        y += 15;
        if (b.desc != null && !b.desc.isEmpty()) y = wrap(b.desc, x + 10, y, cw - 20, mut) + 1;
        if (b.led()) y = wrap("Из MineColonies: построено " + b.game.progress + "%, список ведёт строитель. " + age(b.game.t), x + 10, y, cw - 20, mid) + 1;
        if (b.off) y = wrap((b.game == null || b.game.end == null ? "Неактивна" : b.game.end.equals("done") ? "Построено" : b.game.end.equals("cancel") ? "Отменено" : "Заказ закрыт") + ": её ресурсов нет в заданиях, отмечать собранное нельзя.", x + 10, y, cw - 20, mid) + 1;
        bar(x + 10, y, cw - 20, 7, p);
        textFit(summary(b, its), x + 10, y + 11, cw - 20, mut);
        return y + 20;
    }

    /** How old the numbers are. Not a time of day: Java's time zone may differ from the computer's. The site moves `t` once in five minutes. */
    private static String age(double t) {
        long m = Math.max(0, (System.currentTimeMillis() - (long) t) / 60_000);
        return m < 6 ? "Обновлено только что." : m < 90 ? "Обновлено " + m + " мин назад." : m < 36 * 60 ? "Обновлено " + Math.round(m / 60f) + " ч назад." : "Обновлено " + Math.round(m / 1440f) + " дн. назад.";
    }

    private int build(Model.Build b, int x, int y, int cw) {
        button("← Все постройки", x, y, Look.GHOST, true, () -> { buildId = ""; scroll = 0; });
        List<Model.Item> its = itemsOf(b);
        return card(x, y + BTN_H + 6, cw, line, y1 -> {
            int yy = buildHead(b, its, x, y1, cw) + 6;
            if (!b.goals.isEmpty()) yy = goals(b, x + 10, yy, cw - 20) + 6;
            yy = members(b, x + 10, yy, cw - 20) + 6;
            if (!b.goals.isEmpty() && !its.isEmpty()) { big("Сырьё для добычи", x + 10, yy, 1.2f, ink, false); yy += 14; }
            yy = its.isEmpty() ? wrap(b.led() ? "Добывать больше нечего: всё нужное уже у строителя." : manages(b) ? "Добавьте нужные предметы ниже." : "Предметы ещё не добавлены.", x + 10, yy, cw - 20, mut) : table(b, its, x + 8, yy, cw - 16);
            return manages(b) ? manage(b, its, x + 10, yy + 8, cw - 20) : yy;
        });
    }

    private int members(Model.Build b, int x, int y, int cw) {
        List<Model.Player> ps = b.members.stream().map(playerById::get).filter(p -> p != null).toList();
        if (manages(b)) return editMembers(b, ps, x, y, cw);
        if (ps.isEmpty()) return y - 6;
        text("Участники:", x, y + 2, mut);
        int cx = x + width("Участники:") + 5, left = cx;
        for (Model.Player p : ps) {
            int pw = 14 + width(p.name) + 7;
            if (cx + pw > x + cw && cx > left) { cx = left; y += 13; }
            face(p.name, cx, y, 11);
            text(p.name, cx + 14, y + 2, p.id.equals(s.me.id) ? ok : ink);
            cx += pw;
        }
        return y + 12;
    }

    private int goals(Model.Build b, int x, int y, int cw) {
        List<Model.Goal> list = b.goals.stream().sorted(Comparator.comparing(q -> q.made >= q.qty)).toList();
        long ready = list.stream().filter(q -> q.made >= q.qty).count();
        big("Нужно для постройки", x, y, 1.2f, ink, false);
        String r = "готово " + ready + " из " + list.size();
        text(r, x + cw - width(r), y + 2, ready == list.size() ? ok : mut);
        y += 14;
        boolean mark = !b.off && !b.led() && (manages(b) || b.members.contains(s.me.id));
        int cols = Math.max(1, (cw + 6) / 136), gw = (cw - 6 * (cols - 1)) / cols, gh = mark ? 66 : b.led() ? 58 : 48;
        for (int k = 0; k < list.size(); k++) {
            if (k > 0 && k % cols == 0) y += gh + 6;
            goal(b, list.get(k), x + k % cols * (gw + 6), y, gw, gh, mark);
        }
        y += gh + 5;
        if (b.craft != null && b.craft.stale && manages(b)) {
            text("Рецепты изменились.", x, y + 4, mid);
            button("Пересчитать", x + width("Рецепты изменились.") + 6, y, Look.PLAIN, !working, () -> run("POST", "/api/builds/" + b.id + "/recalc", null, z -> "Сырьё пересчитано", null));
            y += BTN_H + 4;
        }
        if (b.craft != null && b.craft.steps != null && !b.craft.steps.isEmpty()) {
            y = fold("steps:" + b.id, "Весь крафт по шагам", x, y, cw);
            if (toggled.getOrDefault("steps:" + b.id, false)) for (int k = b.craft.steps.size() - 1, n = 1; k >= 0; k--, n++) {
                Model.Step st = b.craft.steps.get(k);
                StringBuilder from = new StringBuilder();
                for (Model.Amount a : st.from) from.append(from.isEmpty() ? "" : " + ").append(a.name).append(' ').append(a.qty);
                y = wrap(n + ". " + from + " → " + st.name + " " + st.made + (st.made > st.qty ? " (останется " + (st.made - st.qty) + ")" : ""), x + 8, y, cw - 8, ink) + 1;
            }
        }
        return y;
    }

    private void goal(Model.Build b, Model.Goal q, int x, int y, int gw, int gh, boolean mark) {
        int made = Math.min(q.made, q.qty);
        boolean done = made >= q.qty;
        box(x, y, gw, gh, row, done ? ok : GOLD);
        icon(q.name, x + 5, y + 5, 24);
        int xw = manages(b) && !b.led() ? confirmWidth("goal:" + q.id, "×", "Убрать?") + 3 : 0;
        textFit(q.name, x + 34, y + 6, gw - 38 - xw, ink);
        if (xw > 0) confirm("goal:" + q.id, "×", "Убрать?", x + gw - xw, y + 3, Look.GHOST, !working, () -> run("DELETE", "/api/builds/" + b.id + "/goals/" + q.id, null, r -> q.name + ": убрано из постройки", null));
        String n = made + " / " + q.qty + " шт.";
        text(n, x + 34, y + 17, done ? ok : mid);
        bar(x + 5, y + 32, gw - 10, 5, q.qty == 0 ? 0 : (double) made / q.qty);
        if (b.led()) textFit("У строителя: " + q.have + " из " + q.qty, x + 5, y + 48, gw - 10, q.have >= q.qty ? ok : mid);
        if (b.led() && q.have >= q.qty) return;
        Model.Recipe r = s.recipes.stream().filter(z -> Names.key(z.name).equals(Names.key(q.name))).findFirst().orElse(null);
        if (r != null && r.out > 0) {
            int crafts = (q.qty - q.have + r.out - 1) / r.out;
            StringBuilder t = new StringBuilder();
            for (Model.Amount a : r.from) t.append(t.isEmpty() ? "Из: " : ", ").append(a.name).append(' ').append(a.qty * (long) crafts);
            textFit(t.toString(), x + 5, y + 39, gw - 10, mut);
        } else { // a raw thing: the site counts it from the table below
            textFit(done ? "Собрано" : "Добыть: отмечают ниже, в сырье", x + 5, y + 39, gw - 10, mut);
            return;
        }
        if (!mark) return;
        int cx = counter("g:" + q.id, made, q.qty, x + 5, y + 49, v -> store.setMade(b, q, v)) + 4;
        if (done) text("Готово", cx, y + 53, ok);
        else button("Готово", cx, y + 49, Look.GO, true, () -> store.setMade(b, q, q.qty));
    }

    // ---------- resource table: one row per resource, opened into the shares of the players

    private final class Group {
        final String key, name;
        final List<Model.Item> items = new ArrayList<>();
        int need, got, free;
        boolean done = true;
        Group(String key, String name) { this.key = key; this.name = name; }
        void add(Model.Item i) {
            items.add(i); need += i.needed; got += i.got();
            if (owner(i).isEmpty()) free += i.needed;
            if (!i.done) done = false;
        }
        Status status() {
            if (done) return new Status("Сдано", ok);
            if (free == need) return new Status("Свободно", no);
            if (free > 0) return new Status("Часть свободна", mid);
            if (got >= need) return new Status("Собрано", mid);
            return got > 0 ? new Status("Собирают", mid) : new Status("Не начато", no);
        }
    }

    private boolean isOpen(Model.Build b, Group q) { return toggled.getOrDefault(b.id + "|" + q.key, q.items.stream().anyMatch(i -> mine(i) && !i.done)); }

    private int table(Model.Build b, List<Model.Item> its, int x, int y, int cw) {
        Map<String, Group> map = new LinkedHashMap<>();
        for (Model.Item i : its.stream().sorted(Comparator.comparingDouble(q -> q.created)).toList())
            map.computeIfAbsent(i.resource.trim().toLowerCase(Locale.ROOT), k -> new Group(k, i.resource)).add(i);
        List<Group> active = map.values().stream().filter(q -> !q.done).toList();
        List<Group> done = map.values().stream().filter(q -> q.done).toList();
        y = groups(b, active, x, y, cw);
        if (!done.isEmpty()) {
            y = fold("done:" + b.id, "Сдано полностью (" + done.size() + ")", x + 2, y + 2, cw - 4);
            if (toggled.getOrDefault("done:" + b.id, false)) y = groups(b, done, x, y, cw);
        }
        return y;
    }

    /** Under the names of the places they are gathered in. */
    private int groups(Model.Build b, List<Group> list, int x, int y, int cw) {
        for (var part : Places.split(list, q -> q.name, s.places)) {
            text(part.place().title(), x + 3, y + 4, mut);
            y += 15;
            for (Group q : part.list()) y = group(b, q, x, y, cw);
        }
        return y;
    }

    private int group(Model.Build b, Group q, int x, int y, int cw) {
        boolean open = isOpen(b, q);
        rect(x, y, cw, 21, open || over(x, y, cw, 21) ? soft : row);
        rect(x, y + 20, cw, 1, soft);
        hit(x, y, cw, 21, "row:" + q.name, () -> { click(); toggled.put(b.id + "|" + q.key, !open); });
        text(open ? "▼" : "▶", x + 3, y + 7, mut);
        icon(q.name, x + 13, y + 2, 16);
        Status st = q.status();
        // columns from the right: status, owners, count, bar; the name takes the rest
        int right = x + cw - 4, stW = 76, faceW = 38, haveW = 62, barW = Math.max(40, cw / 6);
        textFit(st.label, right - stW, y + 7, stW, st.color); right -= stW + 4;
        Set<String> owners = new LinkedHashSet<>();
        for (Model.Item i : q.items) if (!owner(i).isEmpty()) owners.add(owner(i));
        int fx = right - faceW, n = 0;
        for (String id : owners) {
            if (n == 2 && owners.size() > 3) { text("+" + (owners.size() - 2), fx + 26, y + 7, mut); break; }
            face(playerById.get(id).name, fx + n++ * 13, y + 5, 11);
        }
        right -= faceW + 4;
        String have = q.got + "/" + q.need;
        textFit(have, right - Math.min(haveW, width(have)), y + 7, haveW, ink); right -= haveW + 4;
        segments(q.items, right - barW, y + 7, barW); right -= barW + 6;
        String parts = q.items.size() > 1 ? "×" + q.items.size() : "";
        int nx = x + 33, nw = right - nx - (parts.isEmpty() ? 0 : width(parts) + 4);
        textFit(q.name, nx, y + 7, nw, ink);
        if (!parts.isEmpty()) text(parts, nx + Math.min(width(q.name), nw) + 4, y + 7, mut);
        tip(x + 12, y, 18, 20, q.name + ": " + stacks(q.need));
        y += 21;
        if (open) for (Model.Item i : q.items) y = share(b, i, x, y, cw);
        return y;
    }

    /** one segment per share: width is its size, fill what is gathered, colour the player */
    private void segments(List<Model.Item> its, int x, int y, int bw) {
        rect(x, y, bw, 7, line);
        long total = Math.max(1, its.stream().mapToLong(i -> i.needed).sum()), at = 0;
        for (Model.Item i : its) {
            int a = (int) ((bw - 1) * at / total), e = (int) ((bw - 1) * (at + i.needed) / total);
            at += i.needed;
            int sw = Math.max(1, e - a - 1);
            rect(x + 1 + a, y + 1, sw, 5, field);
            if (!owner(i).isEmpty()) rect(x + 1 + a, y + 1, (int) Math.round(sw * (double) i.got() / Math.max(1, i.needed)), 5, Names.player(playerById.get(owner(i)).name));
        }
    }

    private int share(Model.Build b, Model.Item i, int x, int y, int cw) {
        String who = owner(i);
        boolean me = mine(i), can = !b.off && !who.isEmpty() && (me || manages(b));
        rect(x, y, cw, 21, me ? grass & 0xFFFFFF | 0x30000000 : bg);
        rect(x, y + 20, cw, 1, soft);
        int nx = x + 16, right = x + cw - 4;
        if (can) {
            int w1 = 13 + width("Сдано");
            check("Сдано", i.done, right - w1, y + 3, () -> store.setDone(i, !i.done));
            right -= w1 + 8;
            if (!i.done) {
                int sw = buttonWidth("+ст");
                IntConsumer set = v -> store.setGathered(i, v);
                button("+ст", right - sw, y + 3, Look.GHOST, true, () -> set.accept(i.gathered + STACK));
                counter("i:" + i.id, i.gathered, Integer.MAX_VALUE, right - sw - 2 - COUNTER_W, y + 3, set);
                right -= sw + COUNTER_W + 10;
            }
        } else if (who.isEmpty() && canTake(b)) {
            int bw = buttonWidth("Взять себе");
            button("Взять себе", right - bw, y + 3, Look.PLAIN, true, () -> store.take(i));
            right -= bw + 8;
        } else if (!who.isEmpty()) {
            Status st = status(true, i.done, i.needed, i.gathered);
            text(st.label, right - width(st.label), y + 7, st.color);
            right -= width(st.label) + 8;
        }
        String have = i.got() + "/" + i.needed;
        text(have, right - width(have), y + 7, mut);
        right -= width(have) + 8;
        boolean assign = manages(b);
        if (assign) {
            if (over(nx - 2, y, right - nx, 20)) rect(nx - 2, y + 1, right - nx, 18, soft);
            tip(nx - 2, y, right - nx, 20, "Сменить, кто добывает");
            hit(nx - 2, y, right - nx, 20, "assign", () -> { click(); pickAssignee(b, "Кто добывает: " + i.resource, id -> run("PATCH", "/api/items/" + i.id, Map.of("assignee", id), r -> null, null)); });
        }
        if (who.isEmpty()) textFit("свободная часть" + (assign ? " ▾" : ""), nx, y + 7, right - nx, mut);
        else {
            String n = playerById.get(who).name;
            face(n, nx, y + 5, 11);
            textFit(n + (me ? " (вы)" : "") + (assign ? " ▾" : ""), nx + 15, y + 7, right - nx - 15, ink);
        }
        return y + 21;
    }

    private boolean canTake(Model.Build b) { return !b.off && eligible(b, s.me.id); }

    // ---------- scrolling and keys

    private void scrollTo(double mouseY) {
        int view = h - headH;
        double bh = Math.max(16, view * view / (double) contentH);
        scroll = (mouseY - y0 - headH - bh / 2) / (view - bh) * (contentH - view);
    }
    @Override public boolean mouseScrolled(double x, double y, double delta) { if (!super.mouseScrolled(x, y, delta)) scroll -= delta * 24; return true; }
    private boolean dragging;
    @Override public boolean mouseClicked(double x, double y, int button) {
        dragging = button == 0 && x >= x0 + w - 8 && x < x0 + w && y > y0 + headH;
        return super.mouseClicked(x, y, button);
    }
    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (dragging) scrollTo(y);
        return dragging;
    }
    @Override public boolean keyPressed(int k, int scan, int mods) {
        if (!typing() && key != null && key.matches(k, scan)) { onClose(); return true; }
        return super.keyPressed(k, scan, mods);
    }
}
