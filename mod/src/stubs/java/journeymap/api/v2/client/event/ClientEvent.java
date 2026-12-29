package journeymap.api.v2.client.event;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

public abstract class ClientEvent { public final ResourceKey<Level> dimension = stub(); private static <T> T stub() { return null; } }
