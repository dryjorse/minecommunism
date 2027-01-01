package io.github.dryjorse.minecommunism.server;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Everything the checklist keeps, saved as one JSON file. The field names are those of the site, so its data can be taken over as it is. */
final class Data {
    long v = 1;
    List<User> users = new ArrayList<>();
    List<Build> builds = new ArrayList<>();
    List<Share> items = new ArrayList<>();
    List<Colony> colonies = new ArrayList<>();
    /** the admin turned off keeping colonies loaded */
    Boolean noChunks;
    /** null: start with the recipes that come with the mod */
    List<Recipe> recipes;
    /** keys of recipes from the game the admin deleted: they do not come back */
    List<String> noGame = new ArrayList<>();
    /** key of a thing → place chosen by the admin */
    Map<String, String> places = new LinkedHashMap<>();
    /** key of a thing → name of its picture's file */
    Map<String, String> icons = new LinkedHashMap<>();

    /** key of a decorated block's name → the block itself, as the game writes it down: its name alone does not tell what it looks like */
    Map<String, String> looks = new LinkedHashMap<>();

    /** mc: the nick in the game when it differs from the name (accounts brought from the site). admin: an operator, as of the last visit.
     *  all: the admin wants to see every colony's builds, not only what a player would. */
    static final class User { String id, name, mc; boolean admin; Boolean all; /** needs the night: while they are here, everyone has to sleep to skip it */ Boolean night;
        /** took the cape off */ Boolean noCape; /** shows the backpack instead of the cape while wearing both */ Boolean pack; /** the hood is on: no name over the head, no mark on the map */ Boolean hood; /** id of the colony whose cape was chosen; matters only to those in several */ String cape; double created; }

    static final class Amount {
        String name; int qty;
        Amount() {}
        Amount(String name, int qty) { this.name = name; this.qty = qty; }
    }

    static final class Recipe {
        String id, name; int out; List<Amount> from = new ArrayList<>();
        /** brought from the game */
        Boolean game;
    }

    /** have: already with the builder (followed builds). ready: gathered before the thing got a recipe, or made. */
    static final class Goal {
        String id, name; int made;
        /** the game's id of the thing (followed builds) */
        String item;
        int qty, have, ready;
        Goal copy() { Goal g = new Goal(); g.id = id; g.name = name; g.made = made; g.item = item; g.qty = qty; g.have = have; g.ready = ready; return g; }
        int left() { return Math.max(0, qty - have - ready); }
    }

    /** The build follows an order of MineColonies. low: the least that was ever still to bring, by raw resource and by goal ("g:" + id):
     *  only going below it means something new has reached the builder. end: done, cancel, gone. */
    static final class Game { String key, at, hut, type, end; int order, level, progress, hutLevel; double t;
        /** who works in the hut: "" nobody, null not looked yet */
        String builder; Map<String, Integer> low; }

    /** A step of crafting is made: by whom, how many were needed then, how many of a goal were marked before. */
    static final class Mark { String by; long n; int was; }

    static final class Build {
        String id, name, desc = "", colonyId = "";
        double created;
        /** inactive: left out of tasks, nothing can be marked or taken */
        Boolean off;
        List<String> members = new ArrayList<>();
        /** a player's own build: only they and those they invite see it, the admin does not */
        Boolean own;
        String author;
        /** from outside the colony, invited to this build only */
        List<String> helpers;
        List<Goal> goals = new ArrayList<>();
        String craftRoots = "[]";
        /** key of a thing → its step of crafting is made */
        Map<String, Mark> steps;
        /** key of a thing → how the players chose to make it here instead of the common recipe. With `game`: not chosen, only needed for a chosen one. Never changed in place. */
        Map<String, Recipe> picks;
        Game game;
        boolean isOff() { return Boolean.TRUE.equals(off); }
        boolean isOwn() { return Boolean.TRUE.equals(own); }
        /** the game keeps its list, nobody edits it by hand */
        boolean led() { return game != null && game.end == null; }
    }

    /** A player's part of one raw resource. */
    static final class Share {
        String id, buildId, resource, assignee = "";
        int needed, gathered;
        boolean done, craft = true;
        double created;
        Share copy() {
            Share s = new Share();
            s.id = id; s.buildId = buildId; s.resource = resource; s.assignee = assignee; s.needed = needed; s.gathered = gathered; s.done = done; s.craft = craft; s.created = created;
            return s;
        }
        int got() { return done ? needed : Math.min(gathered, needed); }
    }

    static final class Link { String key, owner; List<String> roster = new ArrayList<>(); }

    static final class Colony {
        String id, name, color = "#5b8c32", owner = "";
        double created;
        List<String> members = new ArrayList<>();
        /** the colony of MineColonies it stands for */
        Link link;
        /** orders ("id@x,y,z") whose builds were deleted by hand: they do not come back */
        List<String> skip;
        /** the flag its owner has drawn, see {@link Capes#DRAWING} */
        String drawing;
        /** the last choices of whoever manages its builds: new builds start with them, see {@link Build#picks} */
        Map<String, Recipe> picks;
    }

    /** Fills in what an older or a hand-made file may lack. */
    void repair() {
        if (users == null) users = new ArrayList<>();
        if (builds == null) builds = new ArrayList<>();
        if (items == null) items = new ArrayList<>();
        if (colonies == null) colonies = new ArrayList<>();
        if (noGame == null) noGame = new ArrayList<>();
        if (places == null) places = new HashMap<>();
        if (icons == null) icons = new HashMap<>();
        if (looks == null) looks = new LinkedHashMap<>();
        for (Colony c : colonies) { if (c.owner == null) c.owner = ""; if (c.members == null) c.members = new ArrayList<>(); }
        for (Build b : builds) {
            if (b.desc == null) b.desc = "";
            if (b.colonyId == null) b.colonyId = "";
            if (b.members == null) b.members = new ArrayList<>();
            if (b.goals == null) b.goals = new ArrayList<>();
            if (b.craftRoots == null) b.craftRoots = "[]";
        }
        for (Share i : items) if (i.assignee == null) i.assignee = "";
    }
}
