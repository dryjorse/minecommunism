package io.github.dryjorse.minecommunism.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.dryjorse.minecommunism.server.Data.Colony;
import io.github.dryjorse.minecommunism.server.Data.User;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraftforge.fml.ModList;

import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Whose flag a player wears on the back. The flag is the one drawn in the town hall of MineColonies. */
final class Capes {
    private static final int MAX_LAYERS = 16;
    /** bytes of a drawn flag: three for the cloak and for each of its 20 × 40 dots */
    static final int DRAWING = 3 + 20 * 40 * 3;
    private static final boolean BACKPACKS = ModList.get().isLoaded("travelersbackpack");

    private final Core core;
    /** key of a colony of the game → its flag, [[pattern, colour], …] from the bottom up */
    private final Map<String, JsonArray> flags = new HashMap<>();

    Capes(Core core) { this.core = core; }

    void flag(String key, ListTag layers) { flags.put(key, layers(layers)); }
    static JsonArray layers(ListTag layers) {
        JsonArray a = new JsonArray();
        for (int i = 0; i < Math.min(MAX_LAYERS, layers.size()); i++) {
            CompoundTag t = layers.getCompound(i);
            JsonArray one = new JsonArray();
            one.add(t.getString("Pattern")); one.add(t.getInt("Color"));
            a.add(one);
        }
        return a;
    }

    /** The colonies of the game this player belongs to, their own first. */
    List<Colony> choice(User u) {
        List<Colony> out = new ArrayList<>();
        for (Colony c : core.d.colonies) if (c.link != null && flags.containsKey(c.link.key) && c.members.contains(u.id)) {
            if (c.owner.equals(u.id)) out.add(0, c); else out.add(c);
        }
        return out;
    }

    /** The colony whose cape the player wears, or null. */
    Colony worn(User u) {
        if (u == null || Boolean.TRUE.equals(u.noCape)) return null;
        List<Colony> all = choice(u);
        return all.stream().filter(c -> c.id.equals(u.cape)).findFirst().orElse(all.isEmpty() ? null : all.get(0));
    }

    /** id: a colony of the player; empty: take the cape off. */
    void choose(User u, String id) {
        if (id.isEmpty()) { u.noCape = true; u.hood = null; return; }
        if (choice(u).stream().noneMatch(c -> c.id.equals(id))) throw new Core.Refuse(400, "Вы не состоите в этой колонии");
        u.noCape = null; u.cape = id;
    }

    /** text: the flag in Base64; empty: back to the one from the town hall. */
    void draw(User u, String id, String text) {
        Colony c = core.colony(id);
        if (c == null || c.link == null || !c.owner.equals(u.id)) throw new Core.Refuse(403, "Флаг рисует владелец колонии");
        if (text.isEmpty()) { c.drawing = null; return; }
        try { if (text.length() > 2 * DRAWING || Base64.getDecoder().decode(text).length != DRAWING) throw new IllegalArgumentException(); }
        catch (IllegalArgumentException e) { throw new Core.Refuse(400, "Это не флаг"); }
        c.drawing = text;
    }

    void hood(User u, boolean on) {
        if (on && worn(u) == null) throw new Core.Refuse(400, choice(u).isEmpty() ? "Капюшон есть только у плаща колонии, а вы пока не в колонии" : "Сначала наденьте плащ");
        u.hood = on ? true : null;
    }
    boolean hooded(User u) { return u != null && Boolean.TRUE.equals(u.hood) && worn(u) != null; }

    /** For the player's own window. */
    void tell(User u, JsonObject me) {
        JsonArray all = new JsonArray();
        for (Colony c : choice(u)) {
            JsonObject o = new JsonObject();
            o.addProperty("id", c.id); o.addProperty("name", c.name);
            if (c.owner.equals(u.id)) {
                o.addProperty("mine", true); o.add("flag", flags.get(c.link.key));
                if (c.drawing != null) o.addProperty("draw", c.drawing);
            }
            all.add(o);
        }
        me.add("capes", all);
        Colony c = worn(u);
        me.addProperty("cape", c == null ? "" : c.id);
        me.addProperty("hood", hooded(u));
        if (BACKPACKS) me.addProperty("pack", Boolean.TRUE.equals(u.pack));
    }

    /** Those of the players who would rather show their backpack than the cape over it. */
    JsonArray packs(Map<String, String> players) {
        JsonArray a = new JsonArray();
        players.forEach((id, nick) -> { User u = core.byNick(nick); if (u != null && Boolean.TRUE.equals(u.pack)) a.add(id); });
        return a;
    }

    /** Those of the players who hide under a hood. */
    JsonArray hoods(Map<String, String> players) {
        JsonArray a = new JsonArray();
        players.forEach((id, nick) -> { if (hooded(core.byNick(nick))) a.add(id); });
        return a;
    }

    /** Drawn flags: who wears which, and each of them once. Apart from the others: an older game knows only those. */
    void drawn(Map<String, String> players, JsonObject into) {
        JsonObject who = new JsonObject(), all = new JsonObject();
        players.forEach((id, nick) -> { Colony c = worn(core.byNick(nick)); if (c != null && c.drawing != null) { who.addProperty(id, c.id); all.addProperty(c.id, c.drawing); } });
        into.add("drawn", who); into.add("drawings", all);
    }

    /** players: id in the game → nick. The answer: id → flag, only for those who wear one. */
    JsonObject all(Map<String, String> players) {
        JsonObject o = new JsonObject();
        players.forEach((id, nick) -> { Colony c = worn(core.byNick(nick)); if (c != null) o.add(id, flags.get(c.link.key)); });
        return o;
    }
}
