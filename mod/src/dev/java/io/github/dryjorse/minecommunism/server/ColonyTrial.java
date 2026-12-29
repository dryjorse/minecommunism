package io.github.dryjorse.minecommunism.server;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.mojang.authlib.GameProfile;
import io.github.dryjorse.minecommunism.MineCommunism;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.util.ReferenceCountUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Not part of the mod's jar. On a copy of a real world: -Dminecommunism.trial=on|off,&lt;ids of colonies&gt;. The owners of these colonies join,
 * but stay in the Nether, so the Overworld has no players at all. Says who of the citizens lives and moves, and how long a tick takes.
 */
@Mod.EventBusSubscriber(modid = MineCommunism.ID)
public final class ColonyTrial {
    private static final String[] HOW = System.getProperty("minecommunism.trial", "").split(",");
    private static final Map<UUID, ServerPlayer> players = new HashMap<>();
    private static final Map<Object, int[]> age = new HashMap<>();
    private static final Map<Object, BlockPos> place = new HashMap<>();
    private static int t;

    /** long: long enough for MineColonies to bring back lost citizens. guard: a small new colony, then a slow server, then nobody. */
    private static final boolean LONG = HOW[0].equals("long"), GUARD = HOW[0].equals("guard");

    @SubscribeEvent public static void started(ServerStartedEvent e) { t = HOW[0].isEmpty() || HOW[0].equals("map") ? -1 : 0; }
    /** inside the tick, so that the server counts it */
    @SubscribeEvent public static void slow(TickEvent.LevelTickEvent e) {
        if (GUARD && t > 1000 && t < 1300 && e.phase == TickEvent.Phase.END && e.level.dimension() == Level.OVERWORLD) try { Thread.sleep(50); } catch (InterruptedException x) { throw new RuntimeException(x); }
    }
    @SubscribeEvent public static void tick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || t < 0) return;
        MinecraftServer s = e.getServer();
        for (ServerPlayer p : players.values()) p.doTick();
        t++;
        if (t == 20) {
            s.overworld().setDayTime(s.overworld().getDayTime() / 24000 * 24000 + 1000);
            s.overworld().setWeatherParameters(24000, 0, false, false);
            s.getCommands().performPrefixedCommand(s.createCommandSourceStack(), "colonychunks " + (HOW[0].equals("off") ? "off" : "on"));
        }
        if (t == 300) say(s, "nobody here");
        if (t == 301) for (int k = 1; k < HOW.length; k++) join(s, Integer.parseInt(HOW[k]));
        if (t > 301 && t % 300 == 0) say(s, "owner in the Nether, " + (t - 301) / 20 + " s");
        if (GUARD) {
            if (t == 310) try {
                ServerPlayer p = players.values().iterator().next();
                BlockPos at = new BlockPos(3000, 80, 3000);
                s.overworld().getChunk(at);
                IColonyManager.class.getMethod("createColony", Level.class, BlockPos.class, net.minecraft.world.entity.player.Player.class, String.class, String.class)
                        .invoke(IColonyManager.getInstance(), s.overworld(), at, p, "Small", "Colonial");
            } catch (ReflectiveOperationException x) { MineCommunism.LOG.error("[trial] no small colony", x); }
            if (t == 1000) MineCommunism.LOG.info("[trial guard] slow from here");
            if (t == 1300) MineCommunism.LOG.info("[trial guard] quick again");
            if (t == 2850) { Chunks.linger = 200; for (ServerPlayer p : List.copyOf(players.values())) { s.getPlayerList().remove(p); players.remove(p.getUUID()); } }
            if (t == 3150) { say(s, "left 20 s ago"); s.halt(false); }
            return;
        }
        if (LONG && t < 7600) return;
        if (LONG) { say(s, "at the end"); s.halt(false); return; }
        if (t == 1510) for (ServerPlayer p : List.copyOf(players.values())) { s.getPlayerList().remove(p); players.remove(p.getUUID()); }
        if (t == 1530) { say(s, "owner left"); s.halt(false); }
    }

    private static void join(MinecraftServer s, int id) {
        for (IColony c : IColonyManager.getInstance().getAllColonies()) if (c.getID() == id) c.getPermissions().getPlayers().forEach((u, p) -> {
            if (!p.getName().equals(c.getPermissions().getOwnerName())) return;
            ServerLevel nether = s.getLevel(Level.NETHER);
            ServerPlayer x = new ServerPlayer(s, nether, new GameProfile(u, p.getName()));
            Connection n = new Connection(PacketFlow.SERVERBOUND);
            new EmbeddedChannel(new ChannelOutboundHandlerAdapter() {
                @Override public void write(ChannelHandlerContext ctx, Object m, ChannelPromise d) { ReferenceCountUtil.release(m); d.setSuccess(); }
            }, n);
            s.getPlayerList().placeNewPlayer(n, x);
            x.teleportTo(nether, 0, 100, 0, 0, 0);
            x.setNoGravity(true); x.setInvulnerable(true);
            players.put(u, x);
        });
    }

    private static void say(MinecraftServer s, String when) {
        MineCommunism.LOG.info("[trial {}] {}: tick {} ms, players in the Overworld {}, chunks loaded {}", HOW[0], when, String.format("%.2f", s.getAverageTickTime()), s.overworld().players().size(), s.overworld().getChunkSource().getLoadedChunksCount());
        s.getCommands().performPrefixedCommand(s.createCommandSourceStack(), "colonychunks");
        int all = 0, citizens = 0, run = 0;
        for (var x : s.overworld().getAllEntities()) { all++; if (!x.getType().toString().contains("minecolonies.citizen")) continue; citizens++; if (s.overworld().isPositionEntityTicking(x.blockPosition())) run++; }
        MineCommunism.LOG.info("[trial {}]   entities {}, citizens among them {}, in running chunks {}", HOW[0], all, citizens, run);
        for (IColony c : IColonyManager.getInstance().getAllColonies()) {
            int there = 0, live = 0, moved = 0; StringBuilder still = new StringBuilder();
            for (ICitizenData x : c.getCitizenManager().getCitizens()) {
                var en = x.getEntity().orElse(null);
                if (en == null) { still.append(x.getName()).append(" (absent) "); continue; }
                there++;
                int[] a = age.computeIfAbsent(en, k -> new int[1]);
                BlockPos was = place.put(en, en.blockPosition());
                if (en.tickCount > a[0]) live++; else still.append(x.getName()).append(en.blockPosition().toShortString()).append(' ');
                if (was != null && !was.equals(en.blockPosition())) moved++;
                a[0] = en.tickCount;
            }
            MineCommunism.LOG.info("[trial {}]   colony {}: {}, citizens {}, in the world {}, alive {}, moved {}; not alive: {}", HOW[0], c.getID(), c.getState(), c.getCitizenManager().getCitizens().size(), there, live, moved, still);
        }
    }
}
