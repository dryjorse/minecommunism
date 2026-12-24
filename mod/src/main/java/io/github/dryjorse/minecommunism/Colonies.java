package io.github.dryjorse.minecommunism;

import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.IColonyView;
import com.minecolonies.api.colony.permissions.ColonyPlayer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.world.level.Level;
import net.minecraftforge.fml.ModList;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.regex.Pattern;

/** Reads the player's own colony from MineColonies, when that mod is there. */
final class Colonies {
    private Colonies() {}

    /** What the site gets; the field names are the JSON names. */
    record Report(String server, String dim, int id, String name, String owner, List<String> members) {
        String key() { return server + "|" + dim + "|" + id; }
    }

    /** the site's rule for nicks: MineColonies may also list stand-ins that are not players */
    private static final Pattern NICK = Pattern.compile("[\\p{L}\\p{N}_.\\- ]{2,32}");
    private static boolean broken, warned;

    /** The address of the server the player is on, or empty: worlds on this computer do not count, nor does a game without MineColonies. */
    static String server() {
        if (!ModList.get().isLoaded("minecolonies")) return "";
        ServerData data = Minecraft.getInstance().getCurrentServer();
        String s = System.getProperty("minecommunism.server", data == null ? "" : data.ip);
        return s == null ? "" : s.trim();
    }

    /** Colonies this player owns in the current world. Worlds on this computer do not count. */
    static List<Report> mine(String nick) {
        Minecraft mc = Minecraft.getInstance();
        String server = server();
        if (broken || mc.level == null || server.isEmpty()) return List.of();
        try { return Reader.read(mc.level, server, nick); }
        catch (RuntimeException | LinkageError e) {
            // another version of MineColonies: stop asking, the rest of the mod keeps working. Anything else may pass, so try again
            broken = e instanceof LinkageError;
            if (!warned) MineCommunism.LOG.warn("Cannot read colonies from MineColonies", e);
            warned = true;
            return List.of();
        }
    }

    /** Kept apart so MineColonies' classes are touched only when it is installed. */
    private static final class Reader {
        static List<Report> read(Level level, String server, String nick) {
            List<Report> out = new ArrayList<>();
            for (IColonyView c : IColonyManager.getInstance().getColonyViews(level)) {
                String owner = c.getPermissions().getOwnerName();
                if (owner == null || !owner.equalsIgnoreCase(nick)) continue;
                int neutral = c.getPermissions().getRankNeutral().getId();
                TreeSet<String> members = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
                for (ColonyPlayer p : c.getPlayers().values()) {
                    if (p.getName() == null || !NICK.matcher(p.getName()).matches() || p.getRank() == null) continue;
                    if (!p.getRank().isHostile() && p.getRank().getId() != neutral) members.add(p.getName());
                }
                if (!members.contains(owner)) continue; // not loaded yet
                out.add(new Report(server, c.getDimension().location().toString(), c.getID(), c.getName(), owner, List.copyOf(members)));
            }
            return out;
        }
    }
}
