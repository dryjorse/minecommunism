package io.github.dryjorse.minecommunism;

import java.util.List;
import java.util.Map;

/** What the site sends from /api/state; field names are the JSON names. Lists may be null in a broken answer, see {@link State#ok}. */
public final class Model {
    private Model() {}

    public static class State {
        public long v;
        /** only in the answer to a colony report: linked, waiting, ignored */
        public String status;
        /** only in the answer to an action */
        public String undo, created;
        public int assigned, freed;
        /** only in the answer to a resource scroll */
        public Scrolled scroll;
        public Me me;
        public boolean invite;
        public List<Build> builds;
        public List<Item> items;
        public List<Colony> colonies;
        public List<Recipe> recipes;
        public List<Player> players;
        public Map<String, String> icons;
        /** key of a thing → place chosen by the admin; null from an older site */
        public Map<String, String> places;

        boolean ok() {
            return builds != null && items != null && colonies != null && recipes != null && players != null && icons != null;
        }
    }

    /** What became of the build: an error, or how many raw resources are left to gather. */
    public static class Scrolled { public String name, error; public int left; public boolean off, fresh; }

    public static class Me { public String id, name; public boolean admin; }

    public static class Player { public String id, name, mc; public boolean admin, device; }

    public static class Amount { public String name; public int qty; }

    public static class Goal extends Amount { public String id; public int made; /** already in the builder's hut */ public int have; }

    /** The build follows a builder of MineColonies; end: done, cancel, gone, or null while it is being built. */
    public static class Game { public int progress; public double t; public String end; }

    public static class Step { public String name; public long qty, made; public List<Amount> from; }

    public static class Craft { public List<Step> steps; public boolean stale; }

    public static class Recipe { public String id, name; public int out; /** brought from the game by the mod */ public boolean game; public List<Amount> from; }

    public static class Colony { public String id, name, color, owner; public List<String> members, missing, conflicts; public boolean linked; }

    public static class Build {
        public String id, name, desc, colonyId;
        public double created;
        /** inactive: left out of tasks, nothing can be marked or taken */
        public boolean off;
        public List<String> members;
        /** from outside the colony, invited to this build only; null when there are none */
        public List<String> helpers;
        public List<Goal> goals;
        public Craft craft;
        public Game game;

        /** nobody edits its list by hand */
        boolean led() { return game != null && game.end == null; }
    }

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
