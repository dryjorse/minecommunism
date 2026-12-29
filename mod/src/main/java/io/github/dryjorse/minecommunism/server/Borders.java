package io.github.dryjorse.minecommunism.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.minecolonies.api.colony.IChunkmanagerCapability;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.util.ChunkLoadStorage;
import com.minecolonies.api.util.ColonyUtils;
import com.minecolonies.api.util.Tuple;
import com.minecolonies.core.MineColonies;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.visitors.CollectFields;
import net.minecraft.nbt.visitors.FieldSelector;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;

import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * The land of every colony, for the players' maps. MineColonies keeps the owner in the chunk itself, so it is taken from the chunks that are
 * loaded, once from the disk for the others, and from the list of claims that wait for a chunk to be loaded or made. No chunk is loaded for it.
 */
final class Borders {
    private static final int LOOK_TICKS = 100, READING = 8, START = 4;
    private static final String CAPS = "ForgeCaps", CLAIM = "minecolonies:closecolony", ID = "id";
    /** ChunkLoadStorage tells about its claims only to a loaded chunk */
    private static final Field OWNER = field("owningChanges"), ADD = field("coloniesToAdd"), REMOVE = field("coloniesToRemove"), BUILDING = field("claimingBuilding");
    private static Field field(String name) {
        try { Field f = ChunkLoadStorage.class.getDeclaredField(name); f.setAccessible(true); return f; } catch (NoSuchFieldException e) { throw new NoSuchFieldError(name); }
    }

    /** What is known of a world: chunk → colony, 0 for nobody's. */
    private static final class World {
        final Long2IntOpenHashMap owner = new Long2IntOpenHashMap();
        final LongOpenHashSet asked = new LongOpenHashSet();
    }
    private record Read(ServerLevel level, long chunk, int owner) {}

    private final MinecraftServer server;
    private final Core core;
    private final Map<ServerLevel, World> worlds = new HashMap<>();
    private final ArrayDeque<Read> toRead = new ArrayDeque<>();
    private final Queue<Read> done = new ConcurrentLinkedQueue<>();
    /** the land by worlds, for {@link #near} */
    private Map<ServerLevel, LongOpenHashSet> lands = Map.of();
    private int reading, ticks;
    private JsonObject now = new JsonObject();
    { now.add("colonies", new JsonArray()); }

    Borders(MinecraftServer server, Core core) { this.server = server; this.core = core; }

    JsonObject now() { return now; }

    /** true: the map has changed */
    boolean tick() {
        for (Read r; (r = done.poll()) != null; reading--) worlds.get(r.level).owner.putIfAbsent(r.chunk, r.owner); // a loaded chunk knows better
        while (reading < READING && !toRead.isEmpty()) read(toRead.poll());
        if (ticks++ % LOOK_TICKS != 0) return false;
        JsonArray all = new JsonArray();
        List<IColony> colonies = new ArrayList<>(IColonyManager.getInstance().getAllColonies());
        colonies.sort(Comparator.comparing((IColony c) -> c.getDimension().location().toString()).thenComparingInt(IColony::getID));
        int far = MineColonies.getConfig().getServer().maxColonySize.get();
        Map<ServerLevel, Map<Long, ChunkLoadStorage>> waiting = new HashMap<>();
        Map<ServerLevel, LongOpenHashSet> found = new HashMap<>();
        for (IColony c : colonies) {
            ServerLevel w = server.getLevel(c.getDimension());
            if (w == null) continue;
            JsonArray land = land(c, w, far, waiting.computeIfAbsent(w, Borders::waiting));
            if (land != null && !land.isEmpty()) all.add(tell(c, land));
            LongOpenHashSet chunks = found.computeIfAbsent(w, k -> new LongOpenHashSet());
            if (land == null) { // not read yet: what every colony begins with
                ChunkPos mid = new ChunkPos(c.getCenter());
                for (int x = -START; x <= START; x++) for (int z = -START; z <= START; z++) chunks.add(ChunkPos.asLong(mid.x + x, mid.z + z));
            } else for (int i = 0; i < land.size(); i += 3) for (int n = 0; n < land.get(i + 2).getAsInt(); n++) chunks.add(ChunkPos.asLong(land.get(i + 1).getAsInt() + n, land.get(i).getAsInt()));
        }
        lands = found;
        JsonObject next = new JsonObject();
        next.add("colonies", all);
        if (next.equals(now)) return false;
        now = next;
        return true;
    }

    boolean any(ServerLevel w) { return lands.containsKey(w); }
    /** Is there land of a colony within so many chunks? Asks nothing of the world. */
    boolean near(ServerLevel w, ChunkPos at, int far) {
        LongOpenHashSet land = lands.get(w);
        if (land == null) return false;
        for (int x = -far; x <= far; x++) for (int z = -far; z <= far; z++) if (land.contains(ChunkPos.asLong(at.x + x, at.z + z))) return true;
        return false;
    }

    /** A chunk goes away: its last word, a claim may have come since the last look. */
    void left(ServerLevel w, LevelChunk c) {
        World known = worlds.get(w);
        long at = c.getPos().toLong();
        if (known != null && (known.owner.containsKey(at) || known.asked.contains(at))) known.owner.put(at, ColonyUtils.getOwningColony(c));
    }

    /** The colony's chunks in rows: z, first x, how many, z, … ; null while the disk is still being read, nobody has to see half a colony. */
    private JsonArray land(IColony c, ServerLevel w, int far, Map<Long, ChunkLoadStorage> waiting) {
        World known = worlds.computeIfAbsent(w, k -> new World());
        ChunkPos mid = new ChunkPos(c.getCenter());
        JsonArray rows = new JsonArray();
        List<Read> ask = new ArrayList<>();
        boolean whole = true;
        for (int z = mid.z - far; z <= mid.z + far; z++) {
            int run = 0;
            for (int x = mid.x - far; x <= mid.x + far + 1; x++) {
                boolean ours = false;
                if (x <= mid.x + far) {
                    long at = ChunkPos.asLong(x, z);
                    LevelChunk chunk = w.getChunkSource().getChunkNow(x, z);
                    if (chunk != null) known.owner.put(at, ColonyUtils.getOwningColony(chunk));
                    else if (!known.owner.containsKey(at)) { whole = false; if (known.asked.add(at)) ask.add(new Read(w, at, 0)); }
                    int owner = known.owner.get(at);
                    ChunkLoadStorage more = chunk == null ? waiting.get(at) : null;
                    ours = (more == null ? owner : after(owner, more)) == c.getID();
                }
                if (ours) run++;
                else if (run > 0) { rows.add(z); rows.add(x - run); rows.add(run); run = 0; }
            }
        }
        ask.sort(Comparator.comparingInt(r -> Math.max(Math.abs(ChunkPos.getX(r.chunk) - mid.x), Math.abs(ChunkPos.getZ(r.chunk) - mid.z))));
        toRead.addAll(ask);
        return whole ? rows : null;
    }

    private JsonObject tell(IColony c, JsonArray land) {
        JsonObject o = new JsonObject();
        String world = c.getDimension().location().toString();
        o.addProperty("id", c.getID()); o.addProperty("world", world); o.addProperty("name", c.getName());
        BlockPos p = c.getCenter();
        o.addProperty("x", p.getX()); o.addProperty("y", p.getY()); o.addProperty("z", p.getZ());
        Integer colour = c.getTeamColonyColor() == null ? null : c.getTeamColonyColor().getColor();
        if (colour != null) o.addProperty("colour", colour);
        o.add("flag", Capes.layers(c.getColonyFlag()));
        String key = world + "|" + c.getID();
        for (Data.Colony d : core.d.colonies) if (d.link != null && d.link.key.equals(key) && d.drawing != null) o.addProperty("draw", d.drawing);
        o.add("land", land);
        return o;
    }

    private void read(Read r) {
        reading++;
        CollectFields found = new CollectFields(new FieldSelector(List.of(CAPS, CLAIM), IntTag.TYPE, ID));
        // on the thread of the disk
        r.level.getChunkSource().chunkMap.chunkScanner().scanChunk(new ChunkPos(r.chunk), found).whenComplete((x, e) -> {
            int id = 0;
            if (e == null && found.getResult() instanceof CompoundTag t) id = t.getCompound(CAPS).getCompound(CLAIM).getInt(ID);
            done.add(new Read(r.level, r.chunk, id));
        });
    }

    private static Map<Long, ChunkLoadStorage> waiting(ServerLevel w) {
        Map<Long, ChunkLoadStorage> all = new HashMap<>();
        IChunkmanagerCapability m = w.getCapability(MineColonies.CHUNK_STORAGE_UPDATE_CAP).orElse(null);
        if (m != null) m.getAllChunkStorages().forEach((p, s) -> all.put(p.toLong(), s));
        return all;
    }

    /** Whose the chunk will be once it is loaded, by the rules of MineColonies. A building taken down shows only then: who else claims the chunk is not known here. */
    private static int after(int owner, ChunkLoadStorage s) {
        try {
            List<?> set = (List<?>) OWNER.get(s), add = (List<?>) ADD.get(s), remove = (List<?>) REMOVE.get(s), building = (List<?>) BUILDING.get(s);
            for (Object x : building) if (owner == 0) owner = ((Number) ((Tuple<?, ?>) x).getA()).intValue();
            for (int i = 0; i < Math.max(set.size(), Math.max(add.size(), remove.size())); i++) {
                int a = at(set, i), b = at(add, i), c = at(remove, i);
                if (a > 0) owner = a;
                if (b > 0 && owner == 0) owner = b;
                if (c > 0 && owner == c) owner = 0;
            }
            return owner;
        } catch (IllegalAccessException e) { throw new IllegalAccessError(e.getMessage()); }
    }
    private static int at(List<?> l, int i) { return i < l.size() ? ((Number) l.get(i)).intValue() : 0; }
}
