package io.github.dryjorse.minecommunism.server;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import io.github.dryjorse.minecommunism.MineCommunism;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.raid.Raid;
import net.minecraft.world.entity.raid.Raids;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.PatrolSpawner;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.Map;

/** Not part of the mod's jar. The game's own illagers near a colony and far from it; everything goes through the Host of the server. */
@GameTestHolder(MineCommunism.ID)
@PrefixGameTestTemplate(false)
public final class Quiet {
    private static ServerPlayer player(ServerLevel w, String name) {
        ServerPlayer p = new ServerPlayer(w.getServer(), w, new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), name));
        net.minecraft.network.Connection n = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        new io.netty.channel.embedded.EmbeddedChannel(n);
        w.getServer().getPlayerList().placeNewPlayer(n, p);
        p.setInvulnerable(true); p.setNoGravity(true);
        return p;
    }
    private static void floor(ServerLevel w, BlockPos at) {
        w.setChunkForced(at.getX() >> 4, at.getZ() >> 4, true); w.getChunk(at);
        for (BlockPos b : BlockPos.betweenClosed(at.offset(-3, -1, -3), at.offset(3, -1, 3))) { w.setBlockAndUpdate(b, Blocks.STONE.defaultBlockState()); for (int y = 1; y < 5; y++) w.setBlockAndUpdate(b.above(y), Blocks.AIR.defaultBlockState()); }
    }
    private static int patrol(ServerLevel w, BlockPos at) throws Exception {
        var m = PatrolSpawner.class.getDeclaredMethod("spawnPatrolMember", ServerLevel.class, BlockPos.class, net.minecraft.util.RandomSource.class, boolean.class);
        m.setAccessible(true);
        for (int i = 0; i < 5; i++) m.invoke(new PatrolSpawner(), w, at, w.random, false);
        return count(w, EntityType.PILLAGER, at);
    }
    private static int count(ServerLevel w, EntityType<?> t, BlockPos at) { return w.getEntities(t, e -> e.distanceToSqr(at.getCenter()) < 400).size(); }
    private static Entity put(ServerLevel w, EntityType<? extends Mob> t, BlockPos at, MobSpawnType how) {
        Mob m = t.create(w);
        m.setPos(at.getCenter()); m.setNoAi(true); m.setPersistenceRequired();
        m.finalizeSpawn(w, w.getCurrentDifficultyAt(at), how, null, null);
        w.addFreshEntityWithPassengers(m);
        return m;
    }
    @SuppressWarnings("unchecked") private static Raid raid(ServerLevel w, BlockPos at) throws Exception {
        var f = Raids.class.getDeclaredField("raidMap"); f.setAccessible(true);
        Map<Integer, Raid> all = (Map<Integer, Raid>) f.get(w.getRaids());
        int id = 9000 + all.size();
        Raid r = new Raid(id, w, at); all.put(id, r);
        return r;
    }

    @GameTest(template = "empty", timeoutTicks = 12000) public static void illagersStayAway(GameTestHelper h) throws Exception {
        ServerLevel w = h.getLevel();
        w.getServer().setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);
        int k = 1000 + (int) (System.currentTimeMillis() / 1000 % 100_000) * 10;
        BlockPos home = new BlockPos(-k, 80, k), edge = home.offset(16 * 10, 0, 0), wild = home.offset(16 * 40, 0, 0);
        for (BlockPos b : new BlockPos[]{home, edge, wild}) floor(w, b);
        ServerPlayer a = player(w, "Mayor"), z = player(w, "Wanderer");
        a.teleportTo(home.getX(), 82, home.getZ()); z.teleportTo(wild.getX(), 82, wild.getZ());
        IColony c = (IColony) IColonyManager.class.getMethod("createColony", Level.class, BlockPos.class, Player.class, String.class, String.class).invoke(IColonyManager.getInstance(), w, home, a, "Quiet", "Colonial");
        h.runAfterDelay(260, () -> { try {
            int near = patrol(w, home), side = patrol(w, edge), far = patrol(w, wild);
            MineCommunism.LOG.info("[quiet] of 5 patrols: {} in the colony, {} six chunks from it, {} far away", near, side, far);
            h.assertTrue(near == 0 && side == 0, "a patrol near the colony"); h.assertTrue(far == 5, "no patrols far away: " + far);
            Entity walker = put(w, EntityType.PILLAGER, home, MobSpawnType.NATURAL), tough = put(w, EntityType.VINDICATOR, home, MobSpawnType.EVENT), vex = put(w, EntityType.VEX, home, MobSpawnType.MOB_SUMMONED);
            Entity witch = put(w, EntityType.WITCH, home, MobSpawnType.NATURAL), zombie = put(w, EntityType.ZOMBIE, home, MobSpawnType.NATURAL), away = put(w, EntityType.VINDICATOR, wild, MobSpawnType.EVENT);
            Entity own = put(w, EntityType.PILLAGER, home, MobSpawnType.NATURAL); own.setCustomName(net.minecraft.network.chat.Component.literal("Bob"));
            @SuppressWarnings("unchecked") EntityType<? extends Mob> pirate = (EntityType<? extends Mob>) net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.getValue(new net.minecraft.resources.ResourceLocation("minecolonies:pirate"));
            Entity raider = put(w, pirate, home, MobSpawnType.EVENT);
            Entity lone = put(w, pirate, wild, MobSpawnType.EVENT); // MineColonies itself takes away a raider without its raid
            for (Entity e : new Entity[]{raider, lone}) e.getClass().getMethod("setColony", IColony.class).invoke(e, c); // without one it may crash the game when it looks at its chunk
            for (BlockPos b : new BlockPos[]{edge, wild}) { // the game holds a raid only in a village: a bell somebody has taken
                w.setBlockAndUpdate(b.offset(2, 0, 2), Blocks.BELL.defaultBlockState());
                w.getPoiManager().take(t -> true, (t, p) -> true, b.offset(2, 0, 2), 3);
            }
            Raid here = raid(w, edge), there = raid(w, wild);
            h.assertTrue(w.isVillage(edge) && w.isVillage(wild), "no village for the raids");
            a.teleportTo(edge.getX(), 82, edge.getZ());
            h.runAfterDelay(15, () -> {
                MineCommunism.LOG.info("[quiet] gone: pillager {}, vindicator {}, vex {}; left: witch {}, zombie {}, named {}, pirate {} (in the wild {}), far away {}; raid near stopped {}, far {}", walker.isRemoved(), tough.isRemoved(), vex.isRemoved(),
                        !witch.isRemoved(), !zombie.isRemoved(), !own.isRemoved(), !raider.isRemoved(), !lone.isRemoved(), !away.isRemoved(), here.isStopped(), there.isStopped());
                h.assertTrue(walker.isRemoved() && tough.isRemoved() && vex.isRemoved(), "illagers in the colony");
                h.assertTrue(!witch.isRemoved() && !zombie.isRemoved() && !own.isRemoved() && !away.isRemoved()&& raider.isRemoved() == lone.isRemoved() && !(raider instanceof net.minecraft.world.entity.raid.Raider), "took one too many");
                h.assertTrue(here.isStopped() && !there.isStopped(), "raids");
                there.stop();
                for (Entity e : new Entity[]{witch, zombie, own, away, raider, lone}) e.discard();
                for (Entity e : w.getEntities(EntityType.PILLAGER, e -> true)) e.discard();
                IColonyManager.getInstance().deleteColonyByDimension(c.getID(), false, w.dimension());
                for (BlockPos b : new BlockPos[]{edge, wild}) w.setBlockAndUpdate(b.offset(2, 0, 2), Blocks.AIR.defaultBlockState());
                for (BlockPos b : new BlockPos[]{home, edge, wild}) w.setChunkForced(b.getX() >> 4, b.getZ() >> 4, false);
                w.getServer().getPlayerList().remove(a); w.getServer().getPlayerList().remove(z);
                h.succeed();
            });
        } catch (Exception e) { throw new RuntimeException(e); } });
    }
}
