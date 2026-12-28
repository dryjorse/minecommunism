package io.github.dryjorse.minecommunism.server;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildingextensions.IBuildingExtension;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.permissions.ColonyPlayer;
import com.minecolonies.api.colony.workorders.IServerWorkOrder;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.Tuple;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Keeps colonies loaded while their owner or an officer is on the server, wherever they are: MineColonies lets a colony work without
 * anyone near only then. It keeps what the workers need, not the whole claim: buildings, fields, orders, the workers themselves and a strip around.
 * Nothing is written to the world, so nothing is left behind when the server stops.
 */
final class Chunks {
    private static final TicketType<ChunkPos> TICKET = TicketType.create("minecommunism:colony", Comparator.comparingLong(ChunkPos::toLong));
    /** 2: the chunk itself runs in full, with whoever is in it */
    private static final int REACH = 2;
    private static final int PLAN_TICKS = 40, STEP_TICKS = 10, STEP = 2;
    /** how long after the owner and the officers have left */
    static int linger = 5 * 60 * 20;
    /** MineColonies wants more than 40 loaded chunks of a colony to let it work without anyone near */
    private static final int ENOUGH = 40, MAX_MARGIN = 4, MAX = 600;
    /** how far from its buildings a worker is still looked after, and how big a building can be, in chunks */
    private static final int FAR = 8, HUGE = 12;
    private static final double SLOW_MS = 45, CALM_MS = 30;

    private record Held(ServerLevel level, long chunk) {}
    /** What a colony needs: true for the chunks it cannot do without, false for the strip around. */
    private record Zone(ServerLevel level, Map<Long, Boolean> chunks) {}

    private final MinecraftServer server;
    private final Map<IColony, Integer> seen = new HashMap<>();
    private final Map<IColony, Integer> margins = new HashMap<>();
    private final Map<Held, Boolean> wanted = new LinkedHashMap<>();
    private final Set<Held> held = new HashSet<>();
    private int ticks, slow, calm;
    /** the server cannot keep up: only the chunks nobody can do without */
    private boolean lean;

    Chunks(MinecraftServer server) { this.server = server; }

    void tick(boolean on) {
        ticks++;
        if (ticks % PLAN_TICKS == 0) plan(on);
        if (ticks % STEP_TICKS == 0) step();
        // the game stops everyone in a world without players, even in loaded chunks: the owner may be in the Nether
        ServerLevel last = null;
        for (Held h : held) if (h.level != last) (last = h.level).resetEmptyTime();
    }

    void release() { for (Held h : held) remove(h); held.clear(); wanted.clear(); }

    private void plan(boolean on) {
        double ms = server.getAverageTickTime();
        slow = ms > SLOW_MS ? slow + 1 : 0;
        calm = ms < CALM_MS ? calm + 1 : 0;
        if (slow >= 5) lean = true; else if (calm >= 30) lean = false;

        wanted.clear();
        List<IColony> all = IColonyManager.getInstance().getAllColonies();
        seen.keySet().retainAll(all); margins.keySet().retainAll(all);
        List<Zone> zones = new ArrayList<>();
        if (on) for (IColony c : all) {
            if (managed(c)) seen.put(c, ticks);
            Integer t = seen.get(c);
            if (t == null || ticks - t > linger || !(c.getWorld() instanceof ServerLevel w)) { margins.remove(c); continue; }
            Zone z = zone(c, w, margins.getOrDefault(c, 1));
            zones.add(z);
            // a small colony: everything is loaded and it is still too little to be let to work
            if (z.chunks.keySet().stream().allMatch(k -> held.contains(new Held(w, k)) && w.hasChunk(ChunkPos.getX(k), ChunkPos.getZ(k)))
                    && c.getLoadedChunkCount() <= ENOUGH) margins.merge(c, 2, (a, b) -> Math.min(MAX_MARGIN, a + 1));
        }
        for (boolean must : new boolean[]{true, false}) for (Zone z : zones) z.chunks.forEach((k, m) -> {
            if (m == must && (must || !lean) && wanted.size() < MAX) wanted.putIfAbsent(new Held(z.level, k), m);
        });
        for (Iterator<Held> i = held.iterator(); i.hasNext(); ) { Held h = i.next(); if (!wanted.containsKey(h)) { remove(h); i.remove(); } }
    }

    /** A few at a time: a colony that wakes up is not felt by the players. */
    private void step() {
        if (held.size() == wanted.size() || server.getAverageTickTime() > SLOW_MS) return;
        int n = 0;
        for (Held h : wanted.keySet()) if (held.add(h)) {
            ChunkPos p = new ChunkPos(h.chunk);
            h.level.getChunkSource().addRegionTicket(TICKET, p, REACH, p, true);
            if (++n == STEP) return;
        }
    }
    private static void remove(Held h) { ChunkPos p = new ChunkPos(h.chunk); h.level.getChunkSource().removeRegionTicket(TICKET, p, REACH, p, true); }

    private boolean managed(IColony c) {
        for (Map.Entry<UUID, ColonyPlayer> e : c.getPermissions().getPlayers().entrySet())
            if (e.getValue().getRank() != null && e.getValue().getRank().isColonyManager() && server.getPlayerList().getPlayer(e.getKey()) != null) return true;
        return false;
    }

    private static Zone zone(IColony c, ServerLevel w, int margin) {
        Map<Long, Boolean> out = new LinkedHashMap<>();
        must(out, c.getCenter());
        for (IBuilding b : c.getServerBuildingManager().getBuildings().values()) {
            BlockPos p = b.getPosition();
            must(out, p);
            Tuple<BlockPos, BlockPos> s = b.getCorners();
            if (s == null || s.getA() == null || s.getB() == null) continue;
            ChunkPos at = new ChunkPos(p), a = new ChunkPos(s.getA()), z = new ChunkPos(s.getB());
            if (at.getChessboardDistance(a) > HUGE || at.getChessboardDistance(z) > HUGE) continue; // not set yet
            for (int x = Math.min(a.x, z.x); x <= Math.max(a.x, z.x); x++) for (int y = Math.min(a.z, z.z); y <= Math.max(a.z, z.z); y++) out.put(ChunkPos.asLong(x, y), true);
        }
        for (IBuildingExtension f : c.getServerBuildingManager().getBuildingExtensions(x -> true)) must(out, f.getPosition());
        for (IServerWorkOrder o : c.getWorkManager().getWorkOrders().values()) must(out, o.getLocation());
        List<ChunkPos> own = out.keySet().stream().map(ChunkPos::new).toList();
        for (ICitizenData x : c.getCitizenManager().getCitizens()) {
            BlockPos p = x.getEntity().map(e -> e.blockPosition()).orElse(x.getLastPosition());
            // whoever walked out of the loaded chunks would stand there for good
            if (p != null && own.stream().anyMatch(o -> o.getChessboardDistance(new ChunkPos(p)) <= FAR)) must(out, p);
        }
        for (long k : List.copyOf(out.keySet())) for (int x = -margin; x <= margin; x++) for (int z = -margin; z <= margin; z++)
            out.putIfAbsent(ChunkPos.asLong(ChunkPos.getX(k) + x, ChunkPos.getZ(k) + z), false);
        return new Zone(w, out);
    }
    private static void must(Map<Long, Boolean> out, BlockPos p) { if (p != null && !p.equals(BlockPos.ZERO)) out.put(ChunkPos.asLong(p), true); }

    /** For the admin's command. */
    List<String> report() {
        List<String> out = new ArrayList<>();
        out.add("Мод держит чанков: " + held.size() + " из " + wanted.size() + (lean ? " (сервер перегружен, края отпущены)" : "")
                + String.format(java.util.Locale.ROOT, ", такт %.1f мс из 50", server.getAverageTickTime()));
        for (IColony c : IColonyManager.getInstance().getAllColonies()) {
            Integer t = seen.get(c);
            out.add(c.getName() + ": " + (managed(c) ? "владелец или офицер в сети" : t != null && ticks - t <= linger ? "все вышли, скоро уснёт" : "спит, владельца и офицеров нет в сети")
                    + ", загружено чанков " + c.getLoadedChunkCount() + ", " + switch (c.getState().name()) { case "ACTIVE" -> "работает"; case "UNLOADED" -> "ждёт"; default -> "не работает"; });
        }
        return out;
    }
}
