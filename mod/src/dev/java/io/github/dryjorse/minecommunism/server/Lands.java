package io.github.dryjorse.minecommunism.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import io.github.dryjorse.minecommunism.MineCommunism;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Tuple;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.TreeSet;

/** Not part of the mod's jar. The land of colonies: a new one where nothing is made yet, and with -Ptrial=map all those of a copy of a real world, written to lands.json. */
@GameTestHolder(MineCommunism.ID)
@PrefixGameTestTemplate(false)
@Mod.EventBusSubscriber(modid = MineCommunism.ID)
public final class Lands {
    private static Borders all;
    /** what Host does for the one of the server */
    private static Borders tested;
    @SubscribeEvent public static void left(net.minecraftforge.event.level.ChunkEvent.Unload e) { if (tested != null && e.getLevel() instanceof ServerLevel w && e.getChunk() instanceof net.minecraft.world.level.chunk.LevelChunk c) tested.left(w, c); }
    private static int t, changed;
    private static long took, worst, from;

    @SubscribeEvent public static void started(ServerStartedEvent e) throws Exception {
        if (!System.getProperty("minecommunism.trial", "").equals("map")) return;
        all = new Borders(e.getServer(), new Core(new Data())); from = System.currentTimeMillis();
    }
    @SubscribeEvent public static void tick(TickEvent.ServerTickEvent e) throws Exception {
        if (all == null || e.phase != TickEvent.Phase.END) return;
        long a = System.nanoTime();
        if (all.tick()) { changed++; MineCommunism.LOG.info("[lands] after {} ms: {} of {} colonies", System.currentTimeMillis() - from, all.now().getAsJsonArray("colonies").size(), IColonyManager.getInstance().getAllColonies().size()); }
        long d = System.nanoTime() - a;
        took += d; worst = Math.max(worst, d); t++;
        if (all.now().getAsJsonArray("colonies").size() < IColonyManager.getInstance().getAllColonies().size() && t < 6000 || t < 400) return;
        MineCommunism.LOG.info("[lands] {} ticks, {} ms each, {} ms the longest, {} changes, {} chunks loaded", t, String.format("%.3f", took / 1e6 / t), String.format("%.2f", worst / 1e6), changed, e.getServer().overworld().getChunkSource().getLoadedChunksCount());
        Files.writeString(Path.of("lands.json"), all.now().toString());
        all = null;
        e.getServer().halt(false);
    }

    @GameTest(template = "empty", timeoutTicks = 12000) public static void landNobodyHasSeen(GameTestHelper h) throws Exception {
        ServerLevel w = h.getLevel();
        ServerPlayer p = new ServerPlayer(w.getServer(), w, new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "Settler"));
        net.minecraft.network.Connection n = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        new io.netty.channel.embedded.EmbeddedChannel(n);
        w.getServer().getPlayerList().placeNewPlayer(n, p);
        // a new place every time: the world of the tests stays, and a waiting claim that MineColonies has saved swallows the next ones
        int k = 1000 + (int) (System.currentTimeMillis() / 1000 % 100_000) * 10;
        BlockPos at = new BlockPos(k, 80, -k);
        w.getChunk(at);
        IColonyManager m = IColonyManager.getInstance();
        IColony c = (IColony) IColonyManager.class.getMethod("createColony", Level.class, BlockPos.class, Player.class, String.class, String.class).invoke(m, w, at, p, "Unseen", "Colonial");
        w.getServer().getPlayerList().remove(p);
        // a building that is half outside
        BlockPos far = at.offset(16 * 6, 0, 0);
        // it ends with a message about a building, and there is none; the claims are made by then
        try { Class.forName("com.minecolonies.core.util.ChunkDataHelper").getMethod("claimBuildingChunks", IColony.class, boolean.class, BlockPos.class, int.class, Tuple.class).invoke(null, c, true, far, 1, null); }
        catch (java.lang.reflect.InvocationTargetException e) { if (!(e.getCause() instanceof NullPointerException)) throw e; }
        Borders b = new Borders(w.getServer(), new Core(new Data()));
        tested = b;
        h.onEachTick(b::tick);
        // tests run faster than the clock, the disk does not
        soon(h, () -> !land(b, c).isEmpty(), () -> {
            TreeSet<String> before = land(b, c);
            int loaded = 0;
            ChunkPos mid = new ChunkPos(at);
            for (int x = -4; x <= 8; x++) for (int z = -4; z <= 4; z++) if (w.getChunkSource().getChunkNow(mid.x + x, mid.z + z) != null) loaded++;
            h.assertTrue(before.size() == 9 * 9 + 3 * 3, "chunks of the colony: " + before.size());
            h.assertTrue(loaded < before.size(), "all of it is loaded, nothing is tested");
            MineCommunism.LOG.info("[lands] {} chunks, {} of them loaded", before.size(), loaded);
            TreeSet<String> truth = new TreeSet<>();
            for (int x = -5; x <= 9; x++) for (int z = -5; z <= 5; z++) { int o = com.minecolonies.api.util.ColonyUtils.getOwningColony(w.getChunk(mid.x + x, mid.z + z)); if (o == c.getID()) truth.add(mid.x + x + "," + (mid.z + z)); }
            h.runAfterDelay(210, () -> {
                MineCommunism.LOG.info("[lands] MineColonies: {}, our map: {}", truth.size(), land(b, c).size());
                h.assertTrue(truth.equals(before) && land(b, c).equals(before), "MineColonies says otherwise once the chunks are there");
                m.deleteColonyByDimension(c.getID(), false, w.dimension());
                h.runAfterDelay(210, () -> { h.assertTrue(land(b, c).isEmpty(), "deleted, but still on the map"); MineCommunism.LOG.info("[lands] all right"); h.succeed(); });
            });
        });
    }
    private static void soon(GameTestHelper h, java.util.function.BooleanSupplier ready, Runnable then) { h.runAfterDelay(20, () -> { if (ready.getAsBoolean()) then.run(); else soon(h, ready, then); }); }
    private static TreeSet<String> land(Borders b, IColony c) {
        TreeSet<String> out = new TreeSet<>();
        for (JsonElement x : b.now().getAsJsonArray("colonies")) {
            JsonObject o = x.getAsJsonObject();
            if (o.get("id").getAsInt() != c.getID() || !o.get("world").getAsString().equals(c.getDimension().location().toString())) continue;
            JsonArray r = o.getAsJsonArray("land");
            for (int i = 0; i < r.size(); i += 3) for (int n = 0; n < r.get(i + 2).getAsInt(); n++) out.add(r.get(i + 1).getAsInt() + n + "," + r.get(i));
        }
        return out;
    }
}
