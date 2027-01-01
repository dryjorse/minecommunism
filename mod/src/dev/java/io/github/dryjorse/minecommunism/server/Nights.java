package io.github.dryjorse.minecommunism.server;

import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import io.github.dryjorse.minecommunism.MineCommunism;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

/** Not part of the mod's jar. Two players on a server, one of them sleeps. */
@GameTestHolder(MineCommunism.ID)
@PrefixGameTestTemplate(false)
public final class Nights {
    private static final int NIGHT = 14000;
    private static ServerPlayer sleeper, awake;
    private static long day;

    @GameTest(template = "empty", timeoutTicks = 900) public static void oneSleeperIsEnough(GameTestHelper h) {
        ServerLevel w = h.getLevel();
        sleeper = join(w, "Sleeper"); awake = join(w, "Awake");
        BlockPos bed = h.absolutePos(new BlockPos(1, 1, 1));
        w.setBlock(bed.below(), Blocks.STONE.defaultBlockState(), 3);
        w.setBlock(bed, Blocks.RED_BED.defaultBlockState(), 18);
        h.onEachTick(() -> { if (sleeper != null) { sleeper.doTick(); awake.doTick(); } });
        h.runAfterDelay(5, () -> need(h, false)); // a run that crashed may have left it on
        h.runAfterDelay(20, () -> { h.assertTrue(rule(w) == 0, "by default one is not enough: " + rule(w)); lie(w, bed); });
        h.runAfterDelay(170, () -> {
            h.assertTrue(morning(w), "one sleeper did not end the night: " + w.getDayTime());
            MineCommunism.LOG.info("[nights] one sleeps: morning");
            need(h, true);
        });
        h.runAfterDelay(200, () -> { h.assertTrue(rule(w) == 100, "somebody needs the night, but the rule is " + rule(w)); lie(w, bed); });
        h.runAfterDelay(350, () -> {
            h.assertTrue(!morning(w) && sleeper.isSleeping(), "the night was skipped though it is needed: " + w.getDayTime());
            MineCommunism.LOG.info("[nights] one sleeps, the other needs the night: still night");
            w.getServer().getPlayerList().remove(awake); // whoever left does not hold the night
        });
        h.runAfterDelay(400, () -> {
            h.assertTrue(rule(w) == 0 && morning(w), "held by a player who has left: " + rule(w) + ", " + w.getDayTime());
            MineCommunism.LOG.info("[nights] the other has left: morning");
            awake = join(w, "Awake");
        });
        h.runAfterDelay(430, () -> { h.assertTrue(rule(w) == 100, "the choice was forgotten"); need(h, false); });
        h.runAfterDelay(460, () -> {
            h.assertTrue(rule(w) == 0, "still held");
            MineCommunism.LOG.info("[nights] all right");
            w.getServer().getPlayerList().remove(awake); w.getServer().getPlayerList().remove(sleeper);
            sleeper = awake = null;
            h.succeed();
        });
    }

    private static int rule(ServerLevel w) { return w.getGameRules().getInt(GameRules.RULE_PLAYERS_SLEEPING_PERCENTAGE); }
    private static boolean morning(ServerLevel w) { return w.getDayTime() / 24000 > day; }
    private static void lie(ServerLevel w, BlockPos bed) {
        w.setDayTime(w.getDayTime() / 24000 * 24000 + NIGHT);
        day = w.getDayTime() / 24000;
        w.updateSkyBrightness();
        sleeper.startSleeping(bed);
        w.updateSleepingPlayerList();
    }
    private static void need(GameTestHelper h, boolean yes) {
        JsonObject o = new JsonObject();
        o.addProperty("night", yes);
        Host.Answer a = Host.ask(awake, "PATCH", "/api/me", o);
        h.assertTrue(a.code() == 200 && a.body().getAsJsonObject("me").get("night").getAsBoolean() == yes, "refused: " + a);
    }
    private static ServerPlayer join(ServerLevel w, String name) {
        ServerPlayer p = new ServerPlayer(w.getServer(), w, new GameProfile(UUID.nameUUIDFromBytes(name.getBytes()), name));
        Connection c = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(c);
        w.getServer().getPlayerList().placeNewPlayer(c, p);
        return p;
    }
}
