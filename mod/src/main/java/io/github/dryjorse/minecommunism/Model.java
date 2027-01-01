package io.github.dryjorse.minecommunism;

import java.util.List;
import java.util.Map;

/** What the server answers with; field names are the JSON names. Lists may be null in a broken answer, see {@link State#ok}. */
public final class Model {
    private Model() {}

    public static class State {
        public long v;
        /** only in the answer to an action */
        public String undo, created;
        public int assigned, freed;
        /** the ways to make a thing, only in the answer to that question */
        public List<Variant> variants;
        public Me me;
        public List<Build> builds;
        public List<Item> items;
        public List<Colony> colonies;
        public List<Recipe> recipes;
        public List<Player> players;
        /** who of the players on the server needs the night; null in the answer of an older server */
        public List<String> awake;
        public Map<String, String> icons;
        /** key of a thing → place chosen by the admin */
        public Map<String, String> places;
        /** key of a decorated block's name → the block as the game writes it down */
        public Map<String, String> looks;

        boolean ok() {
            return builds != null && items != null && colonies != null && recipes != null && players != null && icons != null;
        }
    }

    /** all: an admin who sees every colony's builds; null for the others */
    public static class Me { public String id, name; public boolean admin; public Boolean all; /** needs the night: everyone has to sleep to skip it */ public boolean night;
        /** the colonies whose cape the player may wear, null from an older server; the one worn now or "" */ public List<Colony> capes; public String cape;
        /** the backpack is shown instead of the cape; null when the server has no backpacks */ public Boolean pack;
        /** the hood is on; null from an older server */ public Boolean hood; }

    public static class Player { public String id, name, mc; public boolean admin; }

    public static class Amount { public String name; public int qty; }

    public static class Goal extends Amount { public String id; public int made; /** already in the builder's hut */ public int have; }

    /** The build follows a builder of MineColonies; end: done, cancel, gone, or null while it is being built. */
    public static class Game {
        public int progress, hutLevel; public double t; public String end;
        /** only while it is being built: the place "x,y,z", the dimension's id, who works in the hut ("" nobody, null not looked yet) */
        public String at, dim, builder;
    }

    /** qty: needed; made: what comes out, by `out` at a time */
    public static class Step { public String name; public long qty, made; public int out; public List<Amount> from; public Layout layout;
        /** how many ways to make it differ in what is to be gathered, 0 when there is no choice; swap: only in the kind of wood or stone */ public int variants; public boolean swap; }

    /** A way to make a thing. from: of one craft; need: how many of the thing are needed; loses: gathered things of no use then; busy: who gathers what would change, "" when the player may choose. */
    public static class Variant { public String id, busy; public int out; public List<Amount> from, loses; public Layout layout; public boolean now, easy; public long need; public List<Raw> raw; }
    public static class Raw extends Amount { public int stock; public Way way; }

    /** at: table, stonecutter, furnace, cutter. cells: names row by row, "" is empty; may have none. */
    public static class Layout { public String at; public int width; public List<String> cells; }

    /** Who made a step and how many of the thing were needed then. */
    public static class Mark { public String by; public long n; }

    public static class Craft { public List<Step> steps; public boolean stale; }

    public static class Recipe { public String id, name; public int out; /** brought from the game by the mod */ public boolean game; public List<Amount> from; }

    public static class Colony { public String id, name, color, owner; public List<String> members; public boolean linked;
        /** only among the capes of the player's own window, and only when they may draw the flag: what they have drawn, or null, and the flag of the town hall */
        public boolean mine; public String draw; public com.google.gson.JsonArray flag; }

    public static class Build {
        public String id, name, desc, colonyId;
        public double created;
        /** inactive: left out of tasks, nothing can be marked or taken */
        public boolean off;
        /** a player's own build, seen only by its author and those they invite */
        public boolean own;
        public String author;
        public List<String> members;
        /** from outside the colony, invited to this build only; null when there are none */
        public List<String> helpers;
        public List<Goal> goals;
        public Craft craft;
        /** key of a thing → its step of crafting is made */
        public Map<String, Mark> steps;
        public Game game;
        /** key of a thing → the way chosen for this build instead of the common recipe; null when nothing was chosen */
        public Map<String, Recipe> picks;
        /** key of a thing → how many are in the warehouse of its colony; null when nobody has looked */
        public Map<String, Integer> stock;

        /** key of a thing → who in the colony does it; null when nobody has looked or the build is no colony's */
        public Map<String, Way> ways;
        /** what the players have to bring, the workers do the rest */
        public List<Amount> ask;

        Way way(String name) { return ways == null ? null : ways.get(Names.key(name)); }
        /** nobody edits its list by hand */
        boolean led() { return game != null && game.end == null; }
        int inStock(String name) { return stock == null ? 0 : stock.getOrDefault(Names.key(name), 0); }
    }

    /** kind: stock, craft, part (made if `lack` is given), gather, rare, none. by: the workshop. */
    public static class Way { public String kind, by; public List<String> lack; }

    public static class Item {
        public String id, buildId, resource, assignee;
        public int needed, gathered;
        public boolean done, craft;
        public double created;

        Item with(int gathered, boolean done) {
            Item i = new Item();
            i.id = id; i.buildId = buildId; i.resource = resource; i.assignee = assignee; i.needed = needed; i.created = created; i.craft = craft;
            i.gathered = gathered; i.done = done;
            return i;
        }

        /** Counted towards progress: all of it once handed in, otherwise what is gathered, up to the need. */
        int got() { return done ? needed : Math.min(needed, gathered); }
    }
}
