package io.github.dryjorse.minecommunism;

import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.IColonyView;
import com.minecolonies.api.colony.buildings.views.IBuildingView;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.colony.permissions.ColonyPlayer;
import com.minecolonies.api.colony.workorders.IWorkOrderView;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.core.Network;
import com.minecolonies.core.colony.buildings.moduleviews.BuildingResourcesModuleView;
import com.minecolonies.core.colony.buildings.utils.BuildingBuilderResource;
import com.minecolonies.core.network.messages.server.colony.building.MarkBuildingDirtyMessage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Reads what the builders of the colony the player stands in still need. Apart from Colonies: if this breaks with another MineColonies, linking keeps working. */
final class Builders {
    private Builders() {}

    /** What the site gets; the field names are the JSON names. */
    record Thing(String item, String name, int need, int have) {}
    record Hut(String hut, String at, int order, int level, String type, String name, int progress, List<Thing> items) {}
    record Report(String server, String dim, int id, List<String> orders, List<Hut> huts, Map<String, Integer> levels, List<GameRecipes.Recipe> recipes) {
        String key() { return server + "|" + dim + "|" + id; }
    }

    private static final int MAX_HUTS = 50, MAX_THINGS = 400, MAX_COUNT = 1_000_000;
    private static boolean broken, warned;

    /** The colony around the player, when they belong to it; null otherwise. `refresh`: also ask the server for the huts' newest numbers. */
    static Report here(String nick, Model.State site, boolean refresh) {
        Minecraft mc = Minecraft.getInstance();
        String server = Colonies.server();
        if (broken || mc.level == null || mc.player == null || server.isEmpty()) return null;
        try { return Reader.read(mc.player, server, nick, site, refresh); }
        catch (RuntimeException | LinkageError e) {
            broken = e instanceof LinkageError;
            if (!warned) MineCommunism.LOG.warn("Cannot read builders from MineColonies", e);
            warned = true;
            return null;
        }
    }

    /** One hut for the resource scroll: its report, or why there is none. `soon`: the numbers may still be on their way. */
    record Look(Report report, String why, boolean soon, String log) {
        Look(Report report, String why, boolean soon) { this(report, why, soon, null); }
    }

    static Look scroll(Scroll.Target t, String nick, Model.State site) {
        Minecraft mc = Minecraft.getInstance();
        String server = Colonies.server();
        if (server.isEmpty()) return new Look(null, "свиток работает только на сервере, не в одиночном мире.", false);
        if (broken || mc.level == null || mc.player == null) return new Look(null, "не получилось прочитать данные MineColonies.", false);
        try { return Reader.scroll(t, mc.player, server, nick, site); }
        catch (RuntimeException | LinkageError e) {
            MineCommunism.LOG.warn("Cannot read the builder of a resource scroll", e);
            return new Look(null, "не получилось прочитать данные MineColonies.", false);
        }
    }

    private static String at(BlockPos p) { return p.getX() + "," + p.getY() + "," + p.getZ(); }

    /** Kept apart so MineColonies' classes are touched only when it is installed. */
    private static final class Reader {
        static Report read(LocalPlayer player, String server, String nick, Model.State site, boolean refresh) {
            for (IColonyView c : IColonyManager.getInstance().getColonyViews(player.level())) {
                // away from the colony the game keeps old data
                if (!c.getDimension().equals(player.level().dimension()) || !c.isCoordInColony(player.level(), player.blockPosition()) || !member(c, nick)) continue;
                return report(c, player, server, site, refresh);
            }
            return null;
        }

        static Look scroll(Scroll.Target t, LocalPlayer player, String server, String nick, Model.State site) {
            for (IColonyView c : IColonyManager.getInstance().getColonyViews(player.level())) {
                if (c.getID() != t.colony() || !c.getDimension().equals(player.level().dimension())) continue;
                if (!member(c, nick)) return new Look(null, "вы не состоите в этой колонии.", true);
                // MineColonies' own window shows old numbers there too: they could bring a finished build back
                if (!c.isCoordInColony(player.level(), player.blockPosition())) return new Look(null, "вдали от колонии игра показывает старые числа. Подойдите к колонии и откройте свиток ещё раз.", false);
                if (!(c.getClientBuildingManager().getBuildings().get(t.hut()) instanceof IBuildingView b)) break;
                IWorkOrderView o = order(c, b);
                if (o == null) {
                    BuildingResourcesModuleView m = b.getModuleViewByType(BuildingResourcesModuleView.class);
                    if (m == null || m.getResources().isEmpty()) return new Look(null, "у этого строителя сейчас нет заказа.", true);
                    StringBuilder all = new StringBuilder();
                    for (IWorkOrderView x : c.getWorkOrders()) all.append(' ').append(x.getID()).append(" by ").append(x.getClaimedBy());
                    return new Look(null, "не удалось понять, какой заказ строит этот строитель. Пришлите админу файл logs/latest.log.", true, "hut " + b.getPosition() + " works on order " + m.getWorkOrderId() + ", the colony has:" + all);
                }
                List<ItemStack> wanted = new ArrayList<>();
                Hut h = hut(b, o, site, wanted);
                if (h.items().isEmpty()) return new Look(null, "строитель ещё не посчитал ресурсы. Подождите, пока он возьмётся за стройку, и откройте свиток ещё раз.", true);
                return new Look(new Report(server, c.getDimension().location().toString(), c.getID(), List.of(o.getID() + "@" + at(o.getLocation())), List.of(h), Map.of(), GameRecipes.forThings(wanted, site.recipes, player.level())), null, false);
            }
            return new Look(null, "игра не нашла хижину этого строителя. Подойдите к колонии.", true);
        }

        /** What the builder of this hut works on. MineColonies does not always tell; then, as in its own scroll, the most important order the hut has taken. */
        private static IWorkOrderView order(IColonyView c, IBuildingView b) {
            BuildingResourcesModuleView m = b.getModuleViewByType(BuildingResourcesModuleView.class);
            if (m == null) return null;
            IWorkOrderView best = m.getWorkOrderId() < 0 ? null : c.getWorkOrder(m.getWorkOrderId());
            if (best != null) return best;
            for (IWorkOrderView o : c.getWorkOrders())
                if (b.getPosition().equals(o.getClaimedBy()) && (best == null || o.getPriority() > best.getPriority())) best = o;
            return best;
        }

        private static Hut hut(IBuildingView b, IWorkOrderView o, Model.State site, List<ItemStack> wanted) {
            BuildingResourcesModuleView m = b.getModuleViewByType(BuildingResourcesModuleView.class);
            List<Thing> things = new ArrayList<>();
            for (BuildingBuilderResource r : m.getResources().values()) {
                ItemStack s = r.getItemStack();
                if (s.isEmpty() || r.getAmount() <= 0 || things.size() >= MAX_THINGS) continue;
                int need = Math.min(MAX_COUNT, r.getAmount());
                things.add(new Thing(Names.id(s), Names.of(s, site.recipes), need, Math.max(0, Math.min(need, r.getAvailable()))));
                wanted.add(s);
            }
            things.sort(java.util.Comparator.comparing(Thing::item));
            return new Hut(at(b.getPosition()), at(o.getLocation()), o.getID(), Math.max(0, o.getTargetLevel()), o.getWorkOrderType().name(), title(o), Math.max(0, Math.min(100, m.getProgress())), things);
        }

        private static boolean member(IColonyView c, String nick) {
            int neutral = c.getPermissions().getRankNeutral().getId();
            for (ColonyPlayer p : c.getPlayers().values())
                if (nick.equalsIgnoreCase(p.getName()) && p.getRank() != null) return !p.getRank().isHostile() && p.getRank().getId() != neutral;
            return false;
        }

        private static Report report(IColonyView c, LocalPlayer player, String server, Model.State site, boolean refresh) {
            Map<BlockPos, ?> buildings = c.getClientBuildingManager().getBuildings();
            if (buildings.isEmpty()) return null; // not loaded yet
            List<String> orders = new ArrayList<>();
            for (IWorkOrderView o : c.getWorkOrders()) orders.add(o.getID() + "@" + at(o.getLocation()));
            orders.sort(null);
            Map<String, Integer> levels = new TreeMap<>();
            List<Hut> huts = new ArrayList<>();
            List<ItemStack> wanted = new ArrayList<>();
            boolean may = refresh && c.getPermissions().hasPermission(player, Action.MANAGE_HUTS);
            for (Object x : buildings.values()) {
                if (!(x instanceof IBuildingView b)) continue;
                levels.put(at(b.getPosition()), b.getBuildingLevel());
                IWorkOrderView o = order(c, b);
                if (o == null || huts.size() >= MAX_HUTS) continue;
                huts.add(hut(b, o, site, wanted));
                // the game sends a hut's numbers by itself only now and then; this is what MineColonies' own window does
                if (may) Network.getNetwork().sendToServer(new MarkBuildingDirtyMessage(b));
            }
            huts.sort(java.util.Comparator.comparing(Hut::hut));
            return new Report(server, c.getDimension().location().toString(), c.getID(), orders, huts, levels, GameRecipes.forThings(wanted, site.recipes, player.level()));
        }

        private static String title(IWorkOrderView o) {
            // «Улучшение Хижина строителя», and on the next line «1 > 2»
            String name = o.getDisplayName().getString().trim().split("\\s*\\n")[0];
            String what = o.getWorkOrderType() == WorkOrderType.UPGRADE ? " (до " + o.getTargetLevel() + " ур.)" : "";
            if (name.isEmpty()) name = "Стройка";
            return name.substring(0, Math.min(name.length(), 80 - what.length())) + what;
        }
    }
}
