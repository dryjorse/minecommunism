package io.github.dryjorse.minecommunism.server;

import io.github.dryjorse.minecommunism.MineCommunism;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.monster.Vex;
import net.minecraft.world.entity.monster.Witch;
import net.minecraft.world.entity.raid.Raid;
import net.minecraft.world.entity.raid.Raider;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.entity.EntityTypeTest;

/**
 * Keeps the illagers of the game itself away from colonies: their patrols come out of nowhere next to a player and shoot the citizens,
 * and a raid may choose a colony for a village. The raiders of MineColonies are its own mobs and stay as they are.
 */
final class Calm {
    private Calm() {}
    /** chunks around the land: no patrol begins and no raid is held so near */
    private static final int AROUND = 8;
    /** chunks around the land where those who have walked there are taken away; a crossbow does not shoot further */
    private static final int AT = 2;

    /** A patrol is about to begin. Others are let in here: a raid has counted its raiders already and would wait for them. */
    static boolean refuses(Borders land, Entity e) {
        return e instanceof Mob m && m.getSpawnType() == MobSpawnType.PATROL && e.level() instanceof ServerLevel w && land.near(w, e.chunkPosition(), AROUND);
    }

    static void look(MinecraftServer server, Borders land) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            Raid r = p.serverLevel().getRaidAt(p.blockPosition());
            if (r == null || r.isStopped() || !land.near(p.serverLevel(), new ChunkPos(r.getCenter()), AROUND)) continue;
            r.stop(); // the first wave has not come yet
            MineCommunism.LOG.info("A raid of illagers at {} is called off, a colony is near", r.getCenter());
            p.displayClientMessage(Component.literal("Набег отменён: рядом колония"), true);
        }
        for (ServerLevel w : server.getAllLevels()) if (land.any(w))
            for (Mob m : w.getEntities(EntityTypeTest.forClass(Mob.class), m -> evil(m) && land.near(w, m.chunkPosition(), AT))) {
                w.sendParticles(ParticleTypes.POOF, m.getX(), m.getY() + 1, m.getZ(), 12, 0.3, 0.5, 0.3, 0.02);
                m.discard();
            }
    }

    /** One with a name is somebody's own. A witch in a swamp is no illager until she joins them. */
    private static boolean evil(Mob m) {
        if (m.hasCustomName()) return false;
        return m instanceof Vex || m instanceof Raider r && (!(m instanceof Witch) || r.hasActiveRaid() || r.getSpawnType() == MobSpawnType.PATROL);
    }
}
