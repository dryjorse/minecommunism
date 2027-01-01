package io.github.dryjorse.minecommunism.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import io.github.dryjorse.minecommunism.server.Core.Refuse;
import io.github.dryjorse.minecommunism.server.Data.Build;
import io.github.dryjorse.minecommunism.server.Data.Colony;
import io.github.dryjorse.minecommunism.server.Data.Goal;
import io.github.dryjorse.minecommunism.server.Data.Recipe;
import io.github.dryjorse.minecommunism.server.Data.Share;
import io.github.dryjorse.minecommunism.server.Data.User;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static io.github.dryjorse.minecommunism.server.Crafting.key;

/** What players may ask for, and what each of them gets to see. The addresses are those of the site. */
final class Routes {
    private static final String OFF = "Постройка неактивна, отмечать нельзя", GAME = "Список этой постройки ведёт игра";
    private static final String MANAGE = "Это может только админ или владелец колонии", NO_ITEM = "Ресурс не найден", NO_BUILD = "Постройка не найдена", NO_THING = "Вещь не найдена", NUMBER = "Плохое число";
    private static final int MAX_LIST = 200, MAX_OWN = 30;

    private final Core core;
    private final Capes capes;
    Routes(Core core, Capes capes) { this.core = core; this.capes = capes; }

    // ---------- reading a request

    static Integer number(JsonElement v, int max) {
        if (v == null || !v.isJsonPrimitive()) return null;
        try {
            double n = Math.rint(v.getAsDouble());
            return n >= 0 && n <= max ? (int) n : null;
        } catch (NumberFormatException e) { return null; }
    }
    static Integer number(JsonObject b, String name) { return number(b.get(name), Core.MAX_NEED); }
    /** Trimmed text of a fitting length, or null. */
    static String text(JsonElement v, int max) {
        if (!(v instanceof JsonPrimitive p) || !p.isString()) return null;
        String s = p.getAsString().trim();
        return s.isEmpty() || s.length() > max ? null : s;
    }
    private static String raw(JsonObject b, String name) { return b.get(name) instanceof JsonPrimitive p ? p.getAsString() : ""; }
    private static boolean yes(JsonObject b, String name) { return b.get(name) instanceof JsonPrimitive p && p.isBoolean() && p.getAsBoolean(); }
    private static JsonObject object(JsonElement e) { return e instanceof JsonObject o ? o : new JsonObject(); }

    private static List<Data.Amount> list(JsonElement v) {
        if (!(v instanceof JsonArray a) || a.isEmpty()) throw new Refuse(400, "Список пуст");
        if (a.size() > MAX_LIST) throw new Refuse(400, "В списке больше " + MAX_LIST + " строк, разделите его");
        Map<String, Data.Amount> out = new LinkedHashMap<>();
        for (JsonElement e : a) {
            String name = text(object(e).get("name"), 60);
            Integer qty = number(object(e), "qty");
            if (name == null) throw new Refuse(400, "У каждой строки нужно название до 60 символов");
            if (qty == null || qty == 0) throw new Refuse(400, "«" + name + "»: количество должно быть от 1");
            Data.Amount same = out.get(key(name));
            if (same == null) out.put(key(name), new Data.Amount(name, qty));
            else same.qty = (int) Math.min(Core.MAX_NEED + 1L, (long) same.qty + qty);
        }
        return List.copyOf(out.values());
    }
    private Recipe recipe(String name, JsonObject b, Recipe self) {
        List<Data.Amount> from = new ArrayList<>();
        if (b.get("from") instanceof JsonArray a && a.size() <= 9) for (JsonElement e : a) {
            Integer qty = number(object(e).get("qty"), 6400);
            from.add(new Data.Amount(text(object(e).get("name"), 60), qty == null ? 0 : qty));
        }
        return core.recipe(name, number(b.get("out"), 6400), from, self);
    }

    // ---------- what a player sees

    JsonObject state(User u) {
        Data d = core.d;
        JsonObject s = new JsonObject();
        s.addProperty("v", d.v);
        JsonObject me = new JsonObject();
        me.addProperty("id", u.id); me.addProperty("name", u.name); me.addProperty("admin", u.admin);
        if (u.admin) me.addProperty("all", core.seesAll(u));
        me.addProperty("night", Boolean.TRUE.equals(u.night));
        capes.tell(u, me);
        s.add("me", me);
        s.add("awake", Core.GSON.toJsonTree(core.awake));
        JsonArray builds = new JsonArray();
        Set<String> ids = new HashSet<>();
        List<String> names = new ArrayList<>(Core.presets()), things = new ArrayList<>();
        for (Build b : d.builds) {
            if (!core.canSee(u, b)) continue;
            ids.add(b.id);
            for (Goal g : b.goals) things.add(g.name);
            if (b.picks != null) for (Recipe r : b.picks.values()) { things.add(r.name); for (Data.Amount a : r.from) things.add(a.name); }
            builds.add(build(b));
        }
        List<Share> items = d.items.stream().filter(i -> ids.contains(i.buildId)).toList();
        List<Recipe> recipes = d.recipes;
        Map<String, String> icons = d.icons, places = d.places;
        if (!core.seesAll(u)) {
            // recipes brought for another colony's secret build would give its things away, and so would an icon or a place
            Set<String> used = Crafting.reachable(d.recipes, things);
            recipes = d.recipes.stream().filter(r -> r.game == null || used.contains(key(r.name))).toList();
            names.addAll(things);
            for (Recipe r : recipes) { names.add(r.name); for (Data.Amount a : r.from) names.add(a.name); }
            for (Share i : items) names.add(i.resource);
            Set<String> known = new HashSet<>();
            for (String n : names) known.add(key(n));
            icons = new LinkedHashMap<>(icons); icons.keySet().retainAll(known);
            places = new LinkedHashMap<>(places); places.keySet().retainAll(known);
        }
        Map<String, String> looks = new LinkedHashMap<>(d.looks);
        Set<String> seen = new HashSet<>();
        for (String n : things) seen.add(key(n));
        looks.keySet().retainAll(seen);
        s.add("builds", builds);
        s.add("items", Core.GSON.toJsonTree(items));
        s.add("recipes", Core.GSON.toJsonTree(recipes));
        s.add("icons", Core.GSON.toJsonTree(icons));
        s.add("places", Core.GSON.toJsonTree(places));
        s.add("looks", Core.GSON.toJsonTree(looks));
        JsonArray colonies = new JsonArray();
        for (Colony c : d.colonies) {
            JsonObject o = Core.GSON.toJsonTree(c).getAsJsonObject();
            o.remove("link"); o.remove("skip"); o.remove("drawing"); o.remove("picks");
            if (core.inGame(c)) o.addProperty("linked", true);
            colonies.add(o);
        }
        s.add("colonies", colonies);
        JsonArray players = new JsonArray();
        for (User x : d.users) {
            JsonObject o = new JsonObject();
            o.addProperty("id", x.id); o.addProperty("name", x.name); o.addProperty("admin", x.admin); o.addProperty("created", x.created);
            if (u.admin) o.addProperty("mc", x.mc == null ? "" : x.mc);
            players.add(o);
        }
        s.add("players", players);
        return s;
    }

    private JsonObject build(Build b) {
        Crafting.Result craft = core.breakdown(b, Core.demand(b.goals));
        JsonObject o = Core.GSON.toJsonTree(b).getAsJsonObject();
        o.remove("craftRoots"); o.remove("game");
        JsonArray goals = o.getAsJsonArray("goals");
        Set<String> shown = new HashSet<>();
        for (int k = 0; k < b.goals.size(); k++) {
            Goal g = b.goals.get(k);
            shown.add(key(g.name));
            boolean raw = !core.hasRecipe(b, key(g.name));
            if (raw || b.game != null) goals.get(k).getAsJsonObject().addProperty("made", Math.min(g.qty, g.have + (raw ? Core.got(core.shares(b, key(g.name))) : g.ready)));
        }
        if (b.game != null) {
            JsonObject g = new JsonObject();
            g.addProperty("progress", b.game.progress); g.addProperty("t", b.game.t);
            if (b.game.end != null) g.addProperty("end", b.game.end);
            else { // where it is built and who builds; the dimension is the first half of the colony's key
                g.addProperty("at", b.game.at);
                String where = b.game.key.substring(0, b.game.key.lastIndexOf('|'));
                g.addProperty("dim", where.substring(where.lastIndexOf('|') + 1));
                if (b.game.builder != null) { g.addProperty("builder", b.game.builder); g.addProperty("hutLevel", b.game.hutLevel); }
            }
            o.add("game", g);
        }
        JsonObject c = Core.GSON.toJsonTree(craft).getAsJsonObject();
        c.addProperty("stale", !Core.signature(craft.roots()).equals(b.craftRoots));
        for (int k = 0; k < craft.steps().size(); k++) {
            String name = craft.steps().get(k).name();
            JsonObject step = c.getAsJsonArray("steps").get(k).getAsJsonObject();
            Crafting.Layout l = core.layout(b, name);
            if (l != null) step.add("layout", Core.GSON.toJsonTree(l));
            List<Choices.Option> options = b.isOff() ? List.of() : core.choices.list(b, name);
            if (options.size() > 1) { step.addProperty("variants", options.size()); step.addProperty("swap", options.stream().skip(1).allMatch(Choices.Option::swap)); }
        }
        o.add("craft", c);
        Hands hands = core.hands.get(b.id);
        if (hands != null && !b.isOff()) {
            o.add("ways", Core.GSON.toJsonTree(hands.ways)); o.add("ask", Core.GSON.toJsonTree(hands.ask));
        }
        Map<String, Integer> stock = core.stock.get(b.colonyId);
        if (stock != null) {
            JsonObject in = new JsonObject();
            for (Crafting.Qty r : craft.roots()) shown.add(key(r.name()));
            for (Crafting.Step x : craft.steps()) shown.add(key(x.name()));
            for (String k : shown) if (stock.getOrDefault(k, 0) > 0) in.addProperty(k, stock.get(k));
            o.add("stock", in);
        }
        return o;
    }

    // ---------- what a player does

    /** Does what is asked and returns the new state for this player. A refusal changes nothing. */
    JsonObject handle(User u, String m, String path, JsonObject b) {
        JsonObject more = new JsonObject();
        String[] p = new String[5];
        String[] parts = path.replaceFirst("^/api/", "").split("/");
        System.arraycopy(parts, 0, p, 0, Math.min(parts.length, 5));
        if (!(m.equals("GET") && p[0].equals("state"))) { act(u, m, p, b, more); if (!m.equals("GET")) core.save(); }
        JsonObject s = state(u);
        for (var e : more.entrySet()) s.add(e.getKey(), e.getValue());
        return s;
    }

    private void act(User u, String m, String[] p, JsonObject b, JsonObject more) {
        switch (p[0]) {
            case "items" -> { if (p[1] == null) add(u, m, b); else share(u, m, p, b); }
            case "builds" -> { if (p[1] == null) create(u, m, b, more); else build(u, m, p, b, more); }
            case "me" -> {
                if (!m.equals("PATCH")) throw unknown();
                if (b.has("night")) { u.night = yes(b, "night") ? true : null; return; }
                if (b.has("pack")) { u.pack = yes(b, "pack") ? true : null; return; }
                if (b.has("hood")) { capes.hood(u, yes(b, "hood")); return; }
                if (b.has("flag")) { capes.draw(u, raw(b, "flag"), raw(b, "drawing")); return; }
                if (b.has("cape")) { capes.choose(u, raw(b, "cape")); return; }
                if (!u.admin) throw new Refuse(403, "Это может только админ");
                u.all = yes(b, "all") ? true : null;
            }
            default -> admin(u, m, p, b, more);
        }
    }
    private static Refuse unknown() { return new Refuse(404, "Нет такого действия"); }
    private String player(JsonObject b, String name) { String id = raw(b, name); return core.user(id) == null ? "" : id; }

    private void add(User u, String m, JsonObject b) {
        if (!m.equals("POST")) throw unknown();
        Build bl = core.build(raw(b, "buildId"));
        if (!core.canSee(u, bl)) throw new Refuse(404, NO_BUILD);
        if (!core.canManage(u, bl)) throw new Refuse(403, MANAGE);
        String name = text(b.get("resource"), 60);
        Integer needed = number(b, "needed");
        if (name == null || needed == null || needed == 0) throw new Refuse(400, "Укажите ресурс и количество");
        if (bl.led()) throw new Refuse(409, GAME);
        core.addGoal(bl, name, needed, player(b, "assignee"));
    }

    private void share(User u, String m, String[] p, JsonObject b) {
        Share i = core.item(p[1]);
        Build bl = i == null ? null : core.build(i.buildId);
        if (!core.canSee(u, bl)) throw new Refuse(404, NO_ITEM);
        boolean manages = core.canManage(u, bl);
        String what = p[2] == null ? "" : p[2];
        if (m.equals("PATCH") && what.equals("progress")) {
            if (!manages && !i.assignee.equals(u.id)) throw new Refuse(403, "Это не ваше задание");
            if (bl.isOff()) throw new Refuse(409, OFF);
            Integer g = b.has("gathered") ? number(b, "gathered") : Integer.valueOf(i.gathered);
            if (g == null) throw new Refuse(400, NUMBER);
            i.gathered = g;
            if (b.has("done")) { i.done = yes(b, "done"); if (i.done && i.gathered < i.needed) i.gathered = i.needed; }
            return;
        }
        if (m.equals("POST") && what.equals("take")) {
            if (!i.assignee.isEmpty()) throw new Refuse(409, "Этот ресурс уже кто-то взял");
            if (!core.eligible(bl, u.id)) throw new Refuse(403, "Вы не в этой колонии");
            if (bl.isOff()) throw new Refuse(409, OFF);
            i.assignee = u.id;
            core.addMember(bl, u.id);
            return;
        }
        if (!manages) throw new Refuse(403, MANAGE);
        // the shares follow the goals: amounts and names change there
        if (m.equals("DELETE") && what.isEmpty() || b.has("needed") || b.has("resource")) throw new Refuse(400, "Это меняется вверху, в списке «Нужно для постройки»");
        switch (m + " " + what) {
            case "PATCH " -> {
                if (!b.has("assignee")) return;
                String who = raw(b, "assignee");
                if (!who.isEmpty() && core.user(who) == null) throw new Refuse(400, "Игрок не найден");
                i.assignee = who;
                core.addMember(bl, who);
            }
            case "POST split" -> core.split(bl, i);
            case "POST carve" -> {
                Integer amount = number(b, "amount");
                if (amount == null) throw new Refuse(400, NUMBER);
                String who = player(b, "assignee");
                core.carve(i, amount, who);
                core.addMember(bl, who);
            }
            default -> throw unknown();
        }
    }

    private void create(User u, String m, JsonObject b, JsonObject more) {
        if (!m.equals("POST")) throw unknown();
        boolean own = yes(b, "own");
        String cid = own ? "" : raw(b, "colonyId");
        Colony c = cid.isEmpty() ? null : core.colony(cid);
        if (!cid.isEmpty() && c == null) throw new Refuse(404, "Колония не найдена");
        if (c != null && !c.owner.equals(u.id)) throw new Refuse(403, "Постройку колонии добавляет только её владелец");
        if (!own && c == null && !u.admin) throw new Refuse(403, "Общую постройку создаёт только админ");
        if (own && core.d.builds.stream().filter(x -> x.isOwn() && u.id.equals(x.author)).count() >= MAX_OWN) throw new Refuse(400, "Своих построек не больше " + MAX_OWN + ", удалите лишние");
        Build n = new Build();
        n.id = Core.id(); n.name = title(b); n.desc = desc(b); n.created = Core.now();
        n.colonyId = c == null ? "" : c.id;
        n.members = new ArrayList<>(own ? List.of(u.id) : c == null ? core.d.users.stream().map(x -> x.id).toList() : c.members);
        if (own) { n.own = true; n.author = u.id; }
        if (c != null) n.picks = c.picks;
        if (b.has("items")) core.applyList(n, list(b.get("items")), false);
        core.d.builds.add(n);
        more.addProperty("created", n.id);
    }
    private static String title(JsonObject b) {
        String name = text(b.get("name"), 80);
        if (name == null) throw new Refuse(400, "Название: до 80 символов");
        return name;
    }
    private static String desc(JsonObject b) { String s = raw(b, "desc").trim(); return s.substring(0, Math.min(160, s.length())); }

    private void build(User u, String m, String[] p, JsonObject b, JsonObject more) {
        Build bl = core.build(p[1]);
        if (!core.canSee(u, bl)) throw new Refuse(404, NO_BUILD);
        String what = p[2] == null ? "" : p[2];
        if (m.equals("PATCH") && what.equals("goals") && p[3] != null && "made".equals(p[4])) {
            if (!core.canMark(u, bl)) throw new Refuse(403, "Отмечать могут участники постройки");
            if (bl.isOff()) throw new Refuse(409, OFF);
            if (bl.led()) throw new Refuse(409, GAME);
            Goal g = goal(bl, p[3]);
            if (!core.hasRecipe(bl, key(g.name))) throw new Refuse(400, "Эту вещь отмечают ниже, в таблице сырья");
            Integer made = number(b, "made");
            if (made == null) throw new Refuse(400, NUMBER);
            g.made = Math.min(made, g.qty);
            return;
        }
        if (m.equals("PATCH") && what.equals("steps")) {
            if (!core.canMark(u, bl)) throw new Refuse(403, "Отмечать могут участники постройки");
            if (bl.isOff()) throw new Refuse(409, OFF);
            core.mark(bl, u, raw(b, "name"), yes(b, "done"));
            return;
        }
        if (what.equals("variants")) {
            if (m.equals("GET")) { more.add("variants", Core.GSON.toJsonTree(core.choices.tell(u, bl, raw(b, "name")))); return; }
            if (!m.equals("POST")) throw unknown();
            if (bl.isOff()) throw new Refuse(409, "Постройка неактивна");
            more.addProperty("undo", core.choices.choose(u, bl, raw(b, "name"), raw(b, "id")));
            return;
        }
        Core.Snap back = m.equals("POST") && what.equals("undo") ? core.undos.get(raw(b, "token")) : null;
        if (!core.canManage(u, bl) && (back == null || !u.id.equals(back.by))) throw new Refuse(403, MANAGE);
        if (bl.led() && (what.equals("goals") || what.equals("import"))) throw new Refuse(409, GAME);
        if (what.equals("goals")) { goals(m, p[3], bl, b, more); return; }
        switch (m + " " + what) {
            case "PATCH " -> {
                String name = b.has("name") ? title(b) : bl.name;
                if (b.has("colonyId") && !raw(b, "colonyId").equals(bl.colonyId)) move(u, bl, raw(b, "colonyId"));
                bl.name = name;
                if (b.has("off")) bl.off = yes(b, "off") ? true : null;
                if (b.has("desc")) bl.desc = desc(b);
            }
            case "DELETE " -> {
                Colony c = bl.led() ? core.linked(bl.game.key) : null;
                if (c != null) { // the order is still there: do not bring the build back
                    c.skip = c.skip == null ? new ArrayList<>() : new ArrayList<>(c.skip);
                    c.skip.add(Follow.order(bl.game.order, bl.game.at));
                }
                core.d.items.removeIf(i -> i.buildId.equals(bl.id));
                core.d.builds.remove(bl);
            }
            case "POST auto" -> {
                Core.Snap s = core.snapshot(bl);
                more.addProperty("assigned", core.distribute(bl, raw(b, "mode").equals("all")));
                more.addProperty("undo", core.undoable(bl, s, false));
            }
            case "POST members" -> {
                String who = player(b, "playerId");
                if (who.isEmpty()) throw new Refuse(400, "Игрок не найден");
                core.addMember(bl, who);
            }
            case "DELETE members" -> {
                if (bl.isOwn() && bl.author.equals(p[3])) throw new Refuse(400, "Автора из его постройки убрать нельзя");
                Core.Snap s = core.snapshot(bl);
                core.dropMember(bl, p[3]);
                core.dropHelper(bl, p[3]);
                int freed = 0;
                for (Share i : core.itemsOf(bl)) if (i.assignee.equals(p[3]) && !i.done) { i.assignee = bl.isOwn() ? bl.author : ""; freed++; }
                more.addProperty("freed", freed);
                more.addProperty("undo", core.undoable(bl, s, false));
            }
            case "POST import" -> {
                List<Data.Amount> l = list(b.get("items"));
                Core.Snap s = core.snapshot(bl);
                core.applyList(bl, l, raw(b, "mode").equals("replace"));
                more.addProperty("undo", core.undoable(bl, s, true));
            }
            case "POST expand" -> {
                String k = key(raw(b, "resource"));
                List<Share> its = core.shares(bl, k);
                if (its.isEmpty()) throw new Refuse(404, NO_ITEM);
                if (b.get("from") instanceof JsonArray) {
                    if (!u.admin) throw new Refuse(403, "Рецепты задаёт только админ");
                    recipes(with(recipe(its.get(0).resource, b, null), null), more);
                    return;
                }
                if (!core.hasRecipe(bl, k)) throw new Refuse(400, "У этой вещи нет рецепта");
                recount(bl, more);
            }
            case "POST recalc" -> recount(bl, more);
            case "POST undo" -> core.restore(bl, raw(b, "token"));
            default -> throw unknown();
        }
    }
    private static Goal goal(Build bl, String id) {
        return bl.goals.stream().filter(x -> x.id.equals(id)).findFirst().orElseThrow(() -> new Refuse(404, NO_THING));
    }
    private void move(User u, Build bl, String cid) {
        if (bl.isOwn()) throw new Refuse(400, "Личную постройку передать нельзя");
        if (!u.admin) throw new Refuse(403, "Передать постройку может только админ");
        Colony c = core.colony(cid);
        if (!cid.isEmpty() && c == null) throw new Refuse(404, "Колония не найдена");
        bl.colonyId = c == null ? "" : c.id;
        bl.helpers = null; // they were invited by the colony that had it
        core.dropOutsiders(bl);
        if (c != null && bl.members.isEmpty()) bl.members = new ArrayList<>(c.members);
    }
    private void recount(Build bl, JsonObject more) {
        core.checkGoals(bl, bl.goals);
        Core.Snap s = core.snapshot(bl);
        core.sync(bl, "");
        more.addProperty("undo", core.undoable(bl, s, true));
    }

    private void goals(String m, String id, Build bl, JsonObject b, JsonObject more) {
        if (id == null) {
            if (!m.equals("POST")) throw unknown();
            Integer qty = number(b, "qty");
            String name = text(b.get("name"), 60);
            if (qty == null || qty == 0 || name == null) throw new Refuse(400, "Укажите вещь и количество");
            core.addGoal(bl, name, qty, player(b, "assignee"));
            return;
        }
        Goal g = goal(bl, id);
        boolean gone = m.equals("DELETE");
        if (!gone && !m.equals("PATCH")) throw unknown();
        Integer qty = b.has("qty") ? number(b, "qty") : Integer.valueOf(g.qty);
        String name = b.has("name") ? text(b.get("name"), 60) : g.name;
        if (!gone && (qty == null || qty == 0 || name == null)) throw new Refuse(400, "Укажите вещь и количество");
        if (!gone && bl.goals.stream().anyMatch(x -> x != g && key(x.name).equals(key(name)))) throw new Refuse(400, "Такая вещь уже есть в списке");
        List<Goal> next = new ArrayList<>();
        for (Goal x : bl.goals) {
            if (x != g) { next.add(x.copy()); continue; }
            if (gone) continue;
            Goal y = x.copy();
            y.qty = qty; y.name = core.canon(name);
            next.add(y);
        }
        core.checkGoals(bl, next);
        Core.Snap s = core.snapshot(bl);
        if (!gone) { // a raw thing renamed keeps its shares, unless other things use them too
            String from = key(g.name), to = key(name);
            if (!from.equals(to) && !core.hasRecipe(bl, from) && !core.hasRecipe(bl, to) && core.shares(bl, to).isEmpty() && Core.needed(core.shares(bl, from)) == g.qty)
                for (Share i : core.shares(bl, from)) i.resource = core.canon(name);
        }
        bl.goals = next;
        core.sync(bl, "");
        more.addProperty("undo", core.undoable(bl, s, true));
    }

    // ---------- the admin's

    /** The recipes with this one, in the place of `old` if there is one. */
    private List<Recipe> with(Recipe r, Recipe old) {
        List<Recipe> next = new ArrayList<>(core.d.recipes);
        if (old == null) next.add(r); else { r.id = old.id; next.set(next.indexOf(old), r); }
        return next;
    }
    private void recipes(List<Recipe> next, JsonObject more) {
        Core.Changed c = core.setRecipes(next);
        more.addProperty("undo", c.undo());
        more.addProperty("recounted", c.recounted());
    }

    private void admin(User u, String m, String[] p, JsonObject b, JsonObject more) {
        if (!u.admin) throw new Refuse(403, "Это может только админ");
        String id = p[1];
        switch (m + " " + p[0]) {
            case "POST places" -> {
                String name = text(b.get("name"), 60), place = raw(b, "place");
                if (name == null) throw new Refuse(400, "Укажите предмет");
                if (!place.isEmpty() && !Core.PLACES.contains(place)) throw new Refuse(400, "Нет такого раздела");
                if (place.isEmpty()) core.d.places.remove(key(name)); else core.d.places.put(key(name), place);
            }
            case "POST recipes" -> {
                if ("undo".equals(id)) core.undoRecipes(raw(b, "token"));
                else if (id == null) recipes(with(recipe(text(b.get("name"), 60), b, null), null), more);
                else throw unknown();
            }
            case "PATCH recipes" -> {
                Recipe r = recipe(id);
                recipes(with(recipe(text(b.get("name"), 60), b, r), r), more);
            }
            case "DELETE recipes" -> {
                Recipe r = recipe(id);
                List<Recipe> next = new ArrayList<>(core.d.recipes);
                next.remove(r);
                recipes(next, more);
                if (r.game != null && !core.d.noGame.contains(key(r.name))) core.d.noGame.add(key(r.name));
            }
            case "DELETE colonies" -> {
                Colony c = id == null ? null : core.colony(id);
                if (c == null) throw new Refuse(404, "Колония не найдена");
                if (core.inGame(c)) throw new Refuse(409, "Эта колония есть в игре");
                Set<String> gone = new HashSet<>();
                for (Build bl : core.d.builds) if (bl.colonyId.equals(c.id)) gone.add(bl.id);
                core.d.items.removeIf(i -> gone.contains(i.buildId));
                core.d.builds.removeIf(bl -> gone.contains(bl.id));
                core.d.colonies.remove(c);
                core.stock.remove(c.id);
                core.undos.clear();
            }
            case "DELETE players" -> {
                if (p[2] != null) throw unknown();
                User x = core.user(id);
                if (x == null) throw new Refuse(404, "Игрок не найден");
                if (x.admin) throw new Refuse(400, "Админа удалить нельзя");
                Set<String> theirs = new HashSet<>();
                for (Build bl : core.d.builds) if (bl.isOwn() && x.id.equals(bl.author)) theirs.add(bl.id);
                core.d.items.removeIf(i -> theirs.contains(i.buildId));
                core.d.builds.removeIf(bl -> theirs.contains(bl.id));
                for (Share i : core.d.items) if (i.assignee.equals(x.id)) i.assignee = "";
                for (Build bl : core.d.builds) { core.dropMember(bl, x.id); core.dropHelper(bl, x.id); }
                for (Colony c : core.d.colonies) {
                    c.members = new ArrayList<>(c.members);
                    c.members.remove(x.id);
                    if (c.owner.equals(x.id)) c.owner = "";
                }
                core.undos.clear();
                core.d.users.remove(x);
            }
            default -> throw unknown();
        }
    }
    private Recipe recipe(String id) {
        return core.d.recipes.stream().filter(x -> x.id.equals(id)).findFirst().orElseThrow(() -> new Refuse(404, "Рецепт не найден"));
    }
}
