package io.github.dryjorse.minecommunism;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

/** «Крафты», «Игроки» and everything the admin or a colony's owner changes. The server checks every right again. */
abstract class ManageScreen extends Ui {
    final Store store = Store.get();
    Model.State s;
    final Map<String, Model.Player> playerById = new HashMap<>();
    final Map<String, Model.Build> buildById = new HashMap<>();
    static String buildId = "";
    /** an action is on its way: buttons wait, so a double click does nothing twice */
    boolean working;

    private List<String> known = List.of(), pool = List.of();
    private Set<String> crafted = Set.of();

    ManageScreen(Component title) { super(title); }

    abstract int fold(String id, String label, int x, int y, int cw);
    abstract String owner(Model.Item i);
    /** shows a build, or the list of builds for "" */
    abstract void leaveBuild(String id);

    void reindex() {
        crafted = s.recipes.stream().map(r -> Names.key(r.name)).collect(Collectors.toSet());
        List<String> now = Names.known(s.recipes);
        if (!now.equals(known)) { known = now; pool = Names.hints(now); }
    }

    // ---------- rights, the same as on the server

    boolean manages(Model.Build b) {
        if (b != null && b.own) return s.me.id.equals(b.author);
        if (s.me.admin) return true;
        return b != null && s.colonies.stream().anyMatch(c -> c.id.equals(b.colonyId) && s.me.id.equals(c.owner));
    }
    Model.Colony colony(String id) { return s.colonies.stream().filter(c -> c.id.equals(id)).findFirst().orElse(null); }
    boolean eligible(Model.Build b, String playerId) {
        if (b.helpers != null && b.helpers.contains(playerId)) return true;
        if (b.own) return playerId.equals(b.author);
        Model.Colony c = colony(b.colonyId);
        return b.colonyId == null || b.colonyId.isEmpty() || c != null && c.members.contains(playerId);
    }
    /** Shares of active builds: what counts as tasks. */
    List<Model.Item> activeItems() {
        Set<String> off = s.builds.stream().filter(b -> b.off).map(b -> b.id).collect(java.util.stream.Collectors.toSet());
        return s.items.stream().filter(i -> !off.contains(i.buildId)).toList();
    }
    List<Model.Item> itemsOf(Model.Build b) { return s.items.stream().filter(i -> i.buildId.equals(b.id)).toList(); }

    // ---------- actions and what they answer

    private String toast = "";
    private boolean bad;
    private Runnable undo;
    private long toastUntil;

    void say(String text, boolean error, Runnable undo) {
        toast = text; bad = error; this.undo = undo;
        toastUntil = Util.getMillis() + (undo != null ? 15_000 : 5000);
    }

    void toast(int x, int y, int w) {
        if (Util.getMillis() >= toastUntil) return;
        g.pose().pushPose();
        g.pose().translate(0, 0, 350); // above item icons
        int bw = undo == null ? 0 : buttonWidth("Отменить") + 6, tw = Math.min(w, width(toast) + 16 + bw), tx = x + (w - tw) / 2;
        box(tx, y, tw, 21, bad ? RED : card, bad ? line : ok);
        textFit(toast, tx + 8, y + 7, tw - 14 - bw, bad ? WHITE : ink);
        hit(tx, y, tw, 21, () -> toastUntil = 0);
        Runnable back = undo;
        if (back != null) button("Отменить", tx + tw - bw + 2, y + 3, Look.PLAIN, !working, () -> { toastUntil = 0; back.run(); });
        g.pose().popPose();
    }

    /** {@code done}: the message to show, null for none. {@code then} runs only when the server agreed. */
    void run(String method, String path, Object body, Function<Model.State, String> done, Consumer<Model.State> then) {
        if (working) return;
        working = true;
        String build = path.startsWith("/api/builds/") ? path.split("/")[3] : null;
        store.act(method, path, body).whenComplete((r, e) -> {
            working = false;
            if (e != null) return;
            String text = done.apply(r);
            if (then != null) then.accept(r);
            if (text != null) say(text, false, r.undo == null || build == null ? null
                    : () -> run("POST", "/api/builds/" + build + "/undo", Map.of("token", r.undo), x -> "Отменено", null));
        });
    }

    private String field(String id) { return texts.getOrDefault(id, "").strip(); }

    // ---------- a new build

    private static final String NEW = "new";
    private boolean creating;
    /** whom the new build is for: OWN, ALL or a colony's id */
    private String newColony = OWN;
    private static final String OWN = "own", ALL = "all";

    int newBuild(int x, int y, int cw) {
        if (!creating) {
            button("+ Новая постройка", x, y, Look.GO, true, () -> creating = true);
            return y + BTN_H;
        }
        return card(x, y, cw, line, y1 -> {
            int cx = x + 10, iw = cw - 20, yy = y1;
            big("Новая постройка", cx, yy, 1.4f, ink, false);
            yy += 17;
            Runnable create = () -> create(null);
            input("new.name", "Название, напр. Ферма железа", false, cx, yy, iw, importing(NEW) ? null : create); yy += 20;
            input("new.desc", "Описание (необязательно)", false, cx, yy, iw, null); yy += 21;
            // everybody: a build of their own; a colony's owner: one for the colony; the admin: one for everybody
            List<Model.Colony> mine = s.colonies.stream().filter(c -> s.me.id.equals(c.owner)).toList();
            Model.Colony chosen = mine.stream().filter(c -> c.id.equals(newColony)).findFirst().orElse(null);
            if (chosen == null && !(newColony.equals(ALL) && s.me.admin)) newColony = OWN;
            String who = chosen != null ? "Колония " + chosen.name : newColony.equals(ALL) ? "Общая, видят все" : "Своя, видите вы и приглашённые";
            if (mine.isEmpty() && !s.me.admin) { text(fit(who, iw), cx, yy + 4, mut); }
            else button(who + " ▾", cx, yy, Look.PLAIN, true, () -> {
                List<Option> o = new ArrayList<>();
                o.add(new Option("Своя, видите вы и приглашённые", true, () -> newColony = OWN));
                for (Model.Colony c : mine) o.add(new Option("Колония " + c.name, true, () -> newColony = c.id));
                if (s.me.admin) o.add(new Option("Общая, видят все", true, () -> newColony = ALL));
                pick("Кто увидит постройку", o);
            });
            yy += BTN_H + 4;
            if (importing(NEW)) return importList(Map.of(), "Создать постройку", field("new.name").isEmpty() ? "Впишите название постройки выше." : "", cx, yy + 4, iw, (list, replace) -> create(list));
            boolean named = !field("new.name").isEmpty() && !working;
            Flow f = new Flow(cx, yy, iw, BTN_H + 4).place(buttonWidth("Создать"));
            button("Создать", f.x, f.y, Look.GO, named, create);
            f.place(buttonWidth("Создать из списка"));
            button("Создать из списка", f.x, f.y, Look.PLAIN, true, () -> startImport(NEW));
            f.place(buttonWidth("Отмена"));
            button("Отмена", f.x, f.y, Look.GHOST, true, () -> creating = false);
            return f.y + BTN_H;
        });
    }

    private void create(List<Map<String, Object>> list) {
        String name = field("new.name");
        if (name.isEmpty()) return;
        Map<String, Object> b = new HashMap<>(Map.of("name", name, "desc", field("new.desc"), "colonyId", colony(newColony) == null ? "" : newColony, "own", newColony.equals(OWN)));
        if (list != null) b.put("items", list);
        run("POST", "/api/builds", b, r -> "Постройка «" + name + "» создана", r -> {
            creating = false; texts.remove("new.name"); texts.remove("new.desc"); imp = null;
            leaveBuild(r.created);
        });
    }

    // ---------- managing a build: members, resources, handing out

    int editMembers(Model.Build b, List<Model.Player> ps, int x, int y, int cw) {
        Flow f = new Flow(x, y, cw, 18).place(width("Участники:"));
        text("Участники:", f.x, f.y + 4, mut);
        for (Model.Player p : ps) {
            String id = "member:" + b.id + p.id;
            int nw = 14 + width(p.name) + 3, bw = confirmWidth(id, "×", "Убрать?");
            f.place(nw + bw);
            face(p.name, f.x, f.y + 2, 11);
            text(p.name, f.x + 14, f.y + 4, p.id.equals(s.me.id) ? ok : ink);
            if (!b.own || !p.id.equals(b.author)) confirm(id, "×", "Убрать?", f.x + nw, f.y, Look.GHOST, !working, () -> run("DELETE", "/api/builds/" + b.id + "/members/" + p.id, null,
                    r -> p.name + ": больше не участник" + (r.freed > 0 ? (b.own ? ", долей вернулось вам: " : ", свободных долей: ") + r.freed : ""), null));
        }
        List<Model.Player> others = s.players.stream().filter(p -> !b.members.contains(p.id)).sorted(Comparator.comparing((Model.Player p) -> !eligible(b, p.id)).thenComparing(p -> p.name, String.CASE_INSENSITIVE_ORDER)).toList();
        if (!others.isEmpty()) {
            String add = b.own ? "+ пригласить" : "+ игрок";
            f.place(buttonWidth(add));
            button(add, f.x, f.y, Look.PLAIN, !working, () -> pick(b.own ? "Пригласить в свою постройку" : "Добавить в постройку", others.stream().map(p -> new Option(p.name + (!b.own && !eligible(b, p.id) ? " (не из колонии, станет помощником)" : p.admin ? " (админ)" : ""), eligible(b, p.id),
                    () -> run("POST", "/api/builds/" + b.id + "/members", Map.of("playerId", p.id), r -> p.name + (b.own ? ": теперь в вашей постройке" : eligible(b, p.id) ? ": теперь участник" : ": теперь помощник"), null))).toList()));
        }
        return f.y + BTN_H;
    }

    void pickAssignee(Model.Build b, String title, Consumer<String> chosen) { pickAssignee(b, title, "— никто —", chosen); }
    private void pickAssignee(Model.Build b, String title, String none, Consumer<String> chosen) {
        List<Option> o = new ArrayList<>();
        o.add(new Option(none, false, () -> chosen.accept("")));
        for (Model.Player p : s.players) if (b.members.contains(p.id)) o.add(new Option(p.name, true, () -> chosen.accept(p.id)));
        for (Model.Player p : s.players) if (!b.members.contains(p.id) && eligible(b, p.id)) o.add(new Option(p.name + " (станет участником)", false, () -> chosen.accept(p.id)));
        for (Model.Player p : s.players) if (!b.members.contains(p.id) && !eligible(b, p.id)) o.add(new Option(p.name + (b.own ? " (будет приглашён)" : " (не из колонии, станет помощником)"), false, () -> chosen.accept(p.id)));
        pick(title, o);
    }

    private boolean stacks = true;
    private String assignee = "";

    int manage(Model.Build b, List<Model.Item> its, int x, int y, int cw) {
        rect(x, y, cw, 1, soft);
        y += 6;
        if (!b.led()) y = adding(b, x, y, cw);

        Flow f = new Flow(x, y + 3, cw, BTN_H + 4);
        if (!importing(b.id) && !b.led()) { f.place(buttonWidth("Вставить список")); button("Вставить список", f.x, f.y, Look.PLAIN, true, () -> startImport(b.id)); }
        boolean free = its.stream().anyMatch(i -> owner(i).isEmpty());
        f.place(buttonWidth("Раздать свободное"));
        button("Раздать свободное", f.x, f.y, Look.PLAIN, free && !working, () -> distribute(b, "free"));
        tip(f.x, f.y, buttonWidth("Раздать свободное"), BTN_H, "Раздать участникам только свободные доли");
        String again = "again:" + b.id, gone = "gone:" + b.id;
        int aw = confirmWidth(again, "Распределить заново", "Точно перераспределить?");
        f.place(aw);
        confirm(again, "Распределить заново", "Точно перераспределить?", f.x, f.y, Look.PLAIN, !its.isEmpty() && !working, () -> distribute(b, "all"));
        tip(f.x, f.y, aw, BTN_H, "Собрать доли, по которым ещё ничего не собрано, и раздать заново");
        String turn = b.off ? "Сделать активной" : "Сделать неактивной";
        f.place(buttonWidth(turn));
        button(turn, f.x, f.y, b.off ? Look.GO : Look.PLAIN, !working, () -> run("PATCH", "/api/builds/" + b.id, Map.of("off", !b.off), r -> "«" + b.name + (b.off ? "» снова активна" : "» теперь неактивна"), null));
        tip(f.x, f.y, buttonWidth(turn), BTN_H, b.off ? "Вернуть её ресурсы в задания игроков" : "Убрать её ресурсы из заданий. Доли и собранное сохранятся.");
        f.place(confirmWidth(gone, "Удалить постройку", "Точно удалить?"));
        confirm(gone, "Удалить постройку", "Точно удалить?", f.x, f.y, Look.GHOST, !working, () -> run("DELETE", "/api/builds/" + b.id, null, r -> "Постройка удалена", r -> leaveBuild("")));
        return f.y + BTN_H;
    }

    private int adding(Model.Build b, int x, int y, int cw) {
        big("Добавить предмет", x, y, 1.2f, ink, false);
        y += 14;
        boolean recipe = crafted.contains(Names.key(field("add.name")));
        Model.Player who = recipe ? null : playerById.get(assignee);
        String unit = stacks ? "стаков" : "шт.", none = b.own ? "— мне —" : "— никто —", to = (who == null ? none : who.name) + " ▾"; // in an own build what nobody is named for is the author's
        Runnable add = () -> {
            String name = field("add.name");
            long n = number("add.qty") * (stacks ? 64L : 1);
            if (name.isEmpty() || n <= 0) { say("Впишите вещь и количество", true, null); return; }
            Consumer<Model.State> clear = r -> { texts.remove("add.name"); texts.remove("add.qty"); };
            run("POST", "/api/builds/" + b.id + "/goals", Map.of("name", name, "qty", n, "assignee", who == null ? "" : who.id), r -> name + (recipe ? ": сырьё посчитано" : ": добавлено"), clear);
        };
        int nw = Math.min(170, cw);
        Flow f = new Flow(x, y, cw, 21).place(nw);
        input("add.name", "Предмет", pool, f.x, f.y, nw, add);
        f.place(38); digits("add.qty", f.x, f.y, 38, add);
        f.place(buttonWidth(unit)); button(unit, f.x, f.y + 1, Look.PLAIN, true, () -> stacks = !stacks); tip(f.x, f.y, buttonWidth(unit), 17, "Нажмите, чтобы сменить: стаки или штуки");
        f.place(buttonWidth(to)); button(to, f.x, f.y + 1, Look.PLAIN, !recipe, () -> pickAssignee(b, "Кто добывает", none, id -> assignee = id));
        f.place(buttonWidth("Добавить")); button("Добавить", f.x, f.y + 1, Look.GO, !working, () -> { blur(); add.run(); });
        y = f.y + 21;
        if (recipe) y = wrap("Есть рецепт: сырьё для него посчитается само.", x, y, cw, mut) + 2;

        if (importing(b.id)) {
            Map<String, Integer> have = new HashMap<>();
            for (Model.Goal q : b.goals) have.merge(Names.key(q.name), q.qty, Integer::sum);
            y = importList(have, "Внести всё", "", x, y + 4, cw, (list, replace) -> run("POST", "/api/builds/" + b.id + "/import",
                    Map.of("items", list, "mode", replace ? "replace" : "add"), r -> "Внесено строк: " + list.size(), r -> imp = null)) + 6;
        }
        return y;
    }

    private void distribute(Model.Build b, String mode) {
        run("POST", "/api/builds/" + b.id + "/auto", Map.of("mode", mode),
                r -> r.assigned == 0 ? "Раздавать нечего" : (mode.equals("all") ? "Перераспределено долей: " : "Роздано долей: ") + r.assigned, null);
    }

    // ---------- a list from a neural network: copy the prompt, paste the answer from the clipboard, check, send

    private interface Submit { void send(List<Map<String, Object>> list, boolean replace); }
    private static final class Import {
        final String target;
        List<ListImport.Row> rows;
        String error = "";
        boolean replace;
        Import(String target) { this.target = target; }
    }
    private Import imp;

    private boolean importing(String target) { return imp != null && imp.target.equals(target); }
    private void startImport(String target) { imp = new Import(target); }

    private static String prompt(List<String> names) {
        try (InputStream in = ManageScreen.class.getResourceAsStream("/assets/minecommunism/import-prompt.txt")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).strip().replace("{names}", String.join(", ", names));
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    private void paste() {
        ListImport.Parsed p = ListImport.parse(Minecraft.getInstance().keyboardHandler.getClipboard());
        if (p.error() != null) { imp.error = p.error(); return; }
        imp.error = "";
        imp.rows = p.rows();
        for (int k = 0; k < imp.rows.size(); k++) fill(k, imp.rows.get(k).name, imp.rows.get(k).qty);
        if (imp.target.equals(NEW) && field("new.name").isEmpty()) texts.put("new.name", p.build());
    }
    private void fill(int k, String name, int qty) { texts.put("imp.n" + k, name); texts.put("imp.q" + k, qty == 0 ? "" : String.valueOf(qty)); }

    private int importList(Map<String, Integer> have, String label, String blocked, int x, int y, int cw, Submit submit) {
        Import m = imp;
        if (m.rows == null) {
            big("Список от нейросети", x, y, 1.2f, ink, false);
            y = wrap("1. Скопируйте промпт и отправьте его нейросети вместе со скриншотом ресурсов.", x, y + 14, cw, ink) + 2;
            button("Скопировать промпт", x, y, Look.GO, true, () -> { Minecraft.getInstance().keyboardHandler.setClipboard(prompt(known)); say("Промпт скопирован", false, null); });
            y = wrap("2. Скопируйте её ответ целиком и нажмите кнопку.", x, y + BTN_H + 5, cw, ink) + 2;
            int bx = button("Вставить ответ из буфера", x, y, Look.GO, true, this::paste);
            button("Отмена", bx + 4, y, Look.GHOST, true, () -> imp = null);
            y += BTN_H;
            return m.error.isEmpty() ? y : wrap(m.error, x, y + 4, cw, mid);
        }
        big("Проверьте список", x, y, 1.2f, ink, false);
        y += 14;
        int unsure = 0, wrong = 0;
        boolean repeats = false;
        for (int k = 0; k < m.rows.size(); k++) {
            if (unsure(k)) unsure++;
            if (field("imp.n" + k).isEmpty() || number("imp.q" + k) == 0) wrong++;
            repeats |= have.containsKey(Names.key(field("imp.n" + k)));
        }
        if (unsure > 0) y = wrap("Сверьте со скриншотом выделенные строки: " + unsure + ". Нейросеть в них не уверена.", x, y, cw, mid) + 2;
        if (repeats) {
            y = wrap("Часть вещей уже есть в постройке:", x, y, cw, ink) + 1;
            button(m.replace ? "заменить количество ▾" : "прибавить ▾", x, y, Look.PLAIN, true, () -> m.replace = !m.replace);
            y += BTN_H + 4;
        }
        int qw = 52, nw = cw - 20 - qw - 4 - 18;
        for (int k = 0; k < m.rows.size(); k++) {
            int at = k, qty = number("imp.q" + k);
            String name = field("imp.n" + k);
            Integer old = have.get(Names.key(name));
            boolean mark = unsure(k) || qty == 0 || name.isEmpty();
            List<String> notes = new ArrayList<>();
            if (qty >= 64) notes.add(ChecklistScreen.stacks(qty));
            if (crafted.contains(Names.key(name))) notes.add("разложится до сырья");
            if (old != null && qty > 0) notes.add("было " + old + ", станет " + (m.replace ? qty : (long) old + qty));
            int rh = notes.isEmpty() ? 20 : 31;
            if (mark) rect(x - 4, y - 1, 2, rh - 1, mid);
            icon(name, x, y, 16);
            input("imp.n" + k, "Название", pool, x + 20, y, nw, null);
            digits("imp.q" + k, x + 22 + nw, y, qw, null);
            button("×", x + cw - 14, y + 1, 14, Look.GHOST, true, () -> removeRow(at));
            if (!notes.isEmpty()) textFit(String.join(" · ", notes), x + 24, y + 19, cw - 24, mut);
            y += rh;
        }
        if (!blocked.isEmpty() || wrong > 0) y = wrap(!blocked.isEmpty() ? blocked : "Впишите название и количество в каждой строке.", x, y + 1, cw, mid) + 2;
        Flow f = new Flow(x, y + 2, cw, BTN_H + 4);
        String go = label + " (" + m.rows.size() + ")";
        f.place(buttonWidth(go));
        button(go, f.x, f.y, Look.GO, blocked.isEmpty() && wrong == 0 && !m.rows.isEmpty() && !working, () -> {
            List<Map<String, Object>> list = new ArrayList<>();
            for (int k = 0; k < m.rows.size(); k++) list.add(Map.of("name", field("imp.n" + k), "qty", number("imp.q" + k)));
            submit.send(list, m.replace);
        });
        f.place(buttonWidth("Вставить другой")); button("Вставить другой", f.x, f.y, Look.GHOST, true, () -> startImport(m.target));
        f.place(buttonWidth("Отмена")); button("Отмена", f.x, f.y, Look.GHOST, true, () -> imp = null);
        return f.y + BTN_H;
    }
    /** a doubtful row stops being one as soon as it is edited */
    private boolean unsure(int k) {
        ListImport.Row r = imp.rows.get(k);
        return r.unsure && field("imp.n" + k).equals(r.name) && number("imp.q" + k) == r.qty;
    }
    private void removeRow(int k) {
        for (int j = k; j + 1 < imp.rows.size(); j++) { move("imp.n", j); move("imp.q", j); }
        imp.rows.remove(k);
    }
    private void move(String field, int to) { texts.put(field + to, texts.getOrDefault(field + (to + 1), "")); }

    // ---------- «Крафты»

    /** id of the recipe being edited, "" for a new one, null for none */
    private String editing;
    private int parts;

    private void edit(Model.Recipe r) {
        editing = r == null ? "" : r.id;
        parts = r == null ? 1 : r.from.size();
        texts.put("rec.name", r == null ? "" : r.name);
        texts.put("rec.out", r == null ? "1" : String.valueOf(r.out));
        for (int k = 0; k < parts; k++) {
            texts.put("rec.n" + k, r == null ? "" : r.from.get(k).name);
            texts.put("rec.q" + k, r == null ? "1" : String.valueOf(r.from.get(k).qty));
        }
    }

    private int recipeForm(int x, int y, int cw) {
        int qw = 38, nw = Math.min(200, cw - qw - 24);
        input("rec.name", "Что получается, напр. Верстак", pool, x, y, nw, null);
        digits("rec.out", x + nw + 4, y, qw, null);
        tip(x + nw + 4, y, qw, 17, "Сколько выходит за один крафт");
        text("шт. из:", x + nw + qw + 8, y + 5, mut);
        y += 20;
        for (int k = 0; k < parts; k++) {
            int at = k;
            input("rec.n" + k, "Ингредиент, напр. Дубовые доски", pool, x, y, nw, null);
            digits("rec.q" + k, x + nw + 4, y, qw, null);
            button("×", x + nw + qw + 8, y + 1, 14, Look.GHOST, parts > 1, () -> {
                for (int j = at; j + 1 < parts; j++) { move("rec.n", j); move("rec.q", j); }
                parts--;
            });
            y += 20;
        }
        Flow f = new Flow(x, y + 1, cw, BTN_H + 4).place(buttonWidth("+ ингредиент"));
        button("+ ингредиент", f.x, f.y, Look.GHOST, parts < 9, () -> { texts.put("rec.n" + parts, ""); texts.put("rec.q" + parts, "1"); parts++; });
        f.place(buttonWidth("Сохранить"));
        button("Сохранить", f.x, f.y, Look.GO, !working, () -> {
            List<Map<String, Object>> from = new ArrayList<>();
            for (int k = 0; k < parts; k++) from.add(Map.of("name", field("rec.n" + k), "qty", number("rec.q" + k)));
            String name = field("rec.name");
            run(editing.isEmpty() ? "POST" : "PATCH", editing.isEmpty() ? "/api/recipes" : "/api/recipes/" + editing,
                    Map.of("name", name, "out", number("rec.out"), "from", from), r -> "Рецепт «" + name + "» сохранён", r -> editing = null);
        });
        f.place(buttonWidth("Отмена"));
        button("Отмена", f.x, f.y, Look.GHOST, true, () -> editing = null);
        return f.y + BTN_H;
    }

    int crafts(int x, int y, int cw) {
        if (s.me.admin) {
            if ("".equals(editing)) y = card(x, y, cw, line, y1 -> { big("Новый рецепт", x + 10, y1, 1.4f, ink, false); return recipeForm(x + 10, y1 + 17, cw - 20); }) + 8;
            else { button("+ Новый рецепт", x, y, Look.GO, true, () -> edit(null)); y += BTN_H + 6; }
        }
        String q = Names.key(field("rec.search"));
        List<Model.Recipe> list = s.recipes.stream().filter(r -> q.isEmpty() || Names.key(r.name).contains(q) || r.from.stream().anyMatch(a -> Names.key(a.name).contains(q)))
                .sorted(Comparator.comparing(r -> Names.key(r.name))).toList();
        return card(x, y, cw, line, y1 -> {
            int cx = x + 10, iw = cw - 20;
            big("Крафты", cx, y1, 1.4f, ink, false);
            int yy = wrap("По этим рецептам постройки раскладываются до сырья. Вещь без рецепта считается сырьём: её нужно добыть.", cx, y1 + 16, iw, mut) + 3;
            input("rec.search", "Поиск по вещи или ингредиенту", false, cx, yy, Math.min(220, iw), null);
            yy += 22;
            if (list.isEmpty()) return wrap("Ничего не найдено. Попробуйте другое слово.", cx, yy, iw, mut);
            for (Model.Recipe r : list) {
                rect(cx, yy, iw, 1, soft);
                yy += 4;
                if (r.id.equals(editing)) { yy = recipeForm(cx, yy, iw) + 4; continue; }
                String del = "recipe:" + r.id, from = r.from.stream().map(a -> a.name + " " + a.qty).collect(Collectors.joining(" + "));
                int dw = confirmWidth(del, "×", "Удалить?"), ew = buttonWidth("Изменить"), tools = s.me.admin ? dw + ew + 8 : 0;
                icon(r.name, cx, yy, 16);
                textFit(r.name + " × " + r.out + (r.game ? " (из игры)" : ""), cx + 22, yy, iw - 22 - tools, ink);
                int end = wrap("← " + from, cx + 22, yy + 10, iw - 22 - tools, mut);
                if (s.me.admin) {
                    button("Изменить", cx + iw - dw - ew - 4, yy + 1, Look.GHOST, true, () -> edit(r));
                    confirm(del, "×", "Удалить?", cx + iw - dw, yy + 1, Look.GHOST, !working, () -> run("DELETE", "/api/recipes/" + r.id, null, z -> "Рецепт «" + r.name + "» удалён", null));
                }
                yy = end + 3;
            }
            return yy;
        });
    }

    // ---------- «Игроки»

    int players(int x, int y, int cw) {
        List<Model.Player> list = s.players.stream().sorted(Comparator.<Model.Player, Boolean>comparing(p -> !p.admin).thenComparing(p -> p.name, String.CASE_INSENSITIVE_ORDER)).toList();
        y = card(x, y, cw, line, y1 -> {
            int cx = x + 10, iw = cw - 20;
            big("Игроки", cx, y1, 1.4f, ink, false);
            int yy = wrap("Новый игрок появится здесь, когда зайдёт на сервер или вступит в колонию.", cx, y1 + 16, iw, mut) + 3;
            for (Model.Player p : list) yy = player(p, cx, yy, iw);
            return yy;
        }) + 8;
        return s.me.admin ? leftovers(x, y, cw) : y;
    }

    private int player(Model.Player p, int x, int y, int cw) {
        List<Model.Item> its = activeItems().stream().filter(i -> p.id.equals(owner(i))).toList();
        List<Model.Colony> in = s.colonies.stream().filter(k -> k.members.contains(p.id)).sorted(Comparator.comparing(k -> !p.id.equals(k.owner))).toList();
        boolean secret = !s.me.admin && in.stream().anyMatch(k -> !k.members.contains(s.me.id));
        rect(x, y, cw, 1, soft);
        y += 5;
        face(p.name, x, y, 24);
        int tx = x + 31, right = x + cw;
        if (!its.isEmpty()) { String v = ChecklistScreen.pct(ChecklistScreen.progress(its)); right -= width(v); text(v, right, y + 1, ink); right -= 6; }
        String name = p.name + (p.mc != null && !p.mc.isEmpty() && !p.mc.equals(p.name) ? " (в игре " + p.mc + ")" : "");
        textFit(name, tx, y + 1, right - tx - (p.admin ? 40 : 0), p.id.equals(s.me.id) ? ok : ink);
        if (p.admin) text("Админ", tx + Math.min(width(name), right - tx - 40) + 6, y + 1, mid);
        long done = its.stream().filter(i -> i.done).count();
        String info = in.stream().map(k -> k.name + (p.id.equals(k.owner) ? " (владелец)" : "") + " · ").collect(Collectors.joining())
                + (its.isEmpty() ? secret ? "задания скрыты" : "заданий нет" : "заданий " + its.size() + " · сдано " + done + " · осталось " + ChecklistScreen.stacks(ChecklistScreen.left(its)));
        textFit(info, tx, y + 12, x + cw - tx, mut);
        if (!its.isEmpty()) bar(tx, y + 23, x + cw - tx, 6, ChecklistScreen.progress(its));
        y += its.isEmpty() ? 27 : 32;
        if (!s.me.admin || p.admin) return y + 2;
        String del = "player:" + p.id;
        confirm(del, "Удалить", "Точно удалить?", tx, y, Look.GHOST, !working, () -> run("DELETE", "/api/players/" + p.id, null, r -> p.name + ": игрок удалён, его ресурсы стали свободными", null));
        return y + BTN_H + 5;
    }

    // ---------- the admin's: colonies nobody has in the game any more

    private int leftovers(int x, int y, int cw) {
        List<Model.Colony> gone = s.colonies.stream().filter(c -> !c.linked).toList();
        if (gone.isEmpty()) return y;
        return card(x, y, cw, line, y1 -> {
            int cx = x + 10, iw = cw - 20;
            big("Колонии не из игры", cx, y1, 1.4f, ink, false);
            int yy = wrap("Их нет на этом сервере. Если удалить колонию, её постройки тоже удалятся.", cx, y1 + 16, iw, mut) + 3;
            for (Model.Colony c : gone) {
                String del = "colony:" + c.id;
                int dw = confirmWidth(del, "Удалить", "Удалить с постройками?");
                textFit(c.name, cx, yy + 4, iw - dw - 6, ink);
                confirm(del, "Удалить", "Удалить с постройками?", cx + iw - dw, yy, Look.GHOST, !working, () -> run("DELETE", "/api/colonies/" + c.id, null, r -> "Колония «" + c.name + "» удалена", null));
                yy += BTN_H + 3;
            }
            return yy;
        }) + 8;
    }
}
