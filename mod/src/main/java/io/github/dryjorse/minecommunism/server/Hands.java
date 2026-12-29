package io.github.dryjorse.minecommunism.server;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** What the workers of a colony do about a build themselves, and what is left to the players. Not kept: looked up anew after a start. */
final class Hands {
    /**
     * kind: stock (enough in the warehouse), craft (a workshop makes it, everything for it is found in the colony), part (a workshop makes it, if it is given `lack`),
     * gather (a worker brings it), rare (a worker comes across it now and then), none (nobody but the players). by: the name of the workshop.
     */
    record Way(String kind, String by, List<String> lack) {}

    /** key of a thing → who does it */
    final Map<String, Way> ways = new HashMap<>();
    /** what the players have to bring for the workers to do the rest */
    final List<Data.Amount> ask = new ArrayList<>();

    private List<Object> all() {
        List<Object> l = new ArrayList<>(List.of(ways));
        for (Data.Amount a : ask) l.add(a.name + "|" + a.qty);
        return l;
    }
    boolean same(Hands o) { return o != null && all().equals(o.all()); }
}
