package io.github.dryjorse.minecommunism.dev;

import io.github.dryjorse.minecommunism.MineCommunism;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.nio.file.Files;

/** Not part of the mod's jar. The mod on a server without a window. */
@GameTestHolder(MineCommunism.ID)
@PrefixGameTestTemplate(false)
public final class OnServer {
    @GameTest(template = "empty", timeoutTicks = 700) public static void keepsItsData(GameTestHelper h) {
        h.runAfterDelay(500, () -> {
            h.assertTrue(Files.exists(h.getLevel().getServer().getWorldPath(LevelResource.ROOT).resolve(MineCommunism.ID).resolve("data.json")), "no data.json");
            h.succeed();
        });
    }
}
