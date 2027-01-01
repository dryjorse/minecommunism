package io.github.dryjorse.minecommunism.server;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.permissions.ColonyPlayer;
import com.minecolonies.api.colony.workorders.IBuilderWorkOrder;
import com.minecolonies.api.colony.workorders.IServerWorkOrder;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.tileentities.AbstractTileEntityRack;
import com.minecolonies.core.colony.buildings.AbstractBuildingStructureBuilder;
import com.minecolonies.core.colony.buildings.modules.BuildingResourcesModule;
import com.minecolonies.core.colony.buildings.utils.BuildingBuilderResource;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingMiner;
import com.minecolonies.core.colony.workorders.WorkOrderMiner;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.items.IItemHandler;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Reads colonies on the server. The only class that touches MineColonies: it is loaded only when that mod is there. */
final class MineColonies {
    /** MineColonies may also list stand-ins that are not players */
    private static final Pattern NICK = Pattern.compile("[\\p{L}\\p{N}_.\\- ]{2,32}");
    private static final int MAX_THINGS = 400, MAX_COUNT = 1_000_000, MAX_LOOK = 4000;

    private final Core core;
    private final Follow follow;
    private final Titles titles;
    private final GameRecipes recipes;
    /** colonies seen since the server started: one that is gone later was deleted in the game */
    private final Set<String> known = new HashSet<>();
    /** for what the recipes of the game were looked up last: nothing new comes of the same things */
    private final Map<String, List<Object>> asked = new HashMap<>();
    /** what was in each place of a warehouse when it was last loaded */
    private final Map<String, Map<BlockPos, Map<String, Integer>>> stores = new HashMap<>();

    MineColonies(Core core, Capes capes, Follow follow, Titles titles, GameRecipes recipes) { this.core = core; this.capes = capes; this.follow = follow; this.titles = titles; this.recipes = recipes; }

    private final Capes capes;
    private static String key(IColony c) { return c.getDimension().location() + "|" + c.getID(); }
    private static String at(BlockPos p) { return p.getX() + "," + p.getY() + "," + p.getZ(); }

    /** builders, stock: also look at those, which takes longer. */
    void look(boolean builders, boolean stock) {
        Set<String> now = new HashSet<>();
        for (IColony c : IColonyManager.getInstance().getAllColonies()) {
            Data.Colony ours = people(c);
            if (ours == null) continue;
            now.add(key(c));
            if (c.getWorld() == null || !titles.ready()) continue;
            if (builders) builders(c, ours);
            if (stock) stock(c, ours);
        }
        core.present.retainAll(now);
        for (Data.Colony c : core.d.colonies) if (c.link != null && known.contains(c.link.key) && !now.contains(c.link.key)) { stores.remove(c.link.key); core.stock.remove(c.id); core.unlink(c); }
        known.clear(); known.addAll(now);
    }

    private Data.Colony people(IColony c) {
        String owner = c.getPermissions().getOwnerName();
        int neutral = c.getPermissions().getRankNeutral().getId();
        TreeSet<String> members = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (ColonyPlayer p : c.getPermissions().getPlayers().values()) {
            if (p.getName() == null || p.getRank() == null || !NICK.matcher(p.getName()).matches()) continue;
            if (!p.getRank().isHostile() && p.getRank().getId() != neutral) members.add(p.getName());
        }
        if (members.isEmpty()) return null; // abandoned
        for (String n : members) core.meet(n);
        capes.flag(key(c), c.getColonyFlag());
        return core.report(key(c), c.getName(), owner == null ? "" : owner, List.copyOf(members));
    }

    private void builders(IColony c, Data.Colony ours) {
        recipes.mend(follow, c.getWorld());
        Set<String> orders = new HashSet<>();
        for (IServerWorkOrder o : c.getWorkManager().getWorkOrders().values()) if (!(o instanceof WorkOrderMiner)) orders.add(Follow.order(o.getID(), at(o.getLocation())));
        Map<String, Integer> levels = new HashMap<>();
        List<Follow.Hut> huts = new ArrayList<>();
        Set<String> mines = new HashSet<>();
        List<ItemStack> wanted = new ArrayList<>();
        for (IBuilding b : c.getServerBuildingManager().getBuildings().values()) {
            levels.put(at(b.getPosition()), b.getBuildingLevel());
            // to MineColonies a miner is a builder too, but a shaft is the miner's own business, not a build
            if (b instanceof BuildingMiner) { mines.add(at(b.getPosition())); continue; }
            // in a chunk that is not loaded the builder's things cannot be counted: its build waits as it is
            if (!(b instanceof AbstractBuildingStructureBuilder s) || !c.getWorld().isLoaded(b.getPosition())) continue;
            IBuilderWorkOrder o = s.getWorkOrder();
            BuildingResourcesModule m = b.getModule(BuildingResourcesModule.class);
            if (o != null && m != null && !(o instanceof WorkOrderMiner)) huts.add(hut(b, o, m, wanted));
        }
        huts.sort(Comparator.comparing(Follow.Hut::hut));
        follow.forget(key(c), mines);
        follow.follow(ours, new Follow.Report(key(c), orders, huts, levels), h -> {
            List<Object> what = new ArrayList<>(List.of(core.d.recipes));
            for (Follow.Hut x : h) for (Follow.Thing t : x.items()) what.add(t.item());
            List<Object> before = asked.put(key(c), what);
            boolean same = before != null && before.get(0) == what.get(0) && before.subList(1, before.size()).equals(what.subList(1, what.size()));
            return same ? List.of() : recipes.forThings(wanted, c.getWorld());
        }, true);
        looks(key(c), wanted);
    }

    /** Decorated blocks as they are, for the players' windows. */
    private void looks(String key, List<ItemStack> wanted) {
        Map<String, String> by = new HashMap<>();
        for (ItemStack s : wanted) {
            if (GameRecipes.materials(s).isEmpty()) continue;
            CompoundTag t = new CompoundTag();
            t.putString("id", BuiltInRegistries.ITEM.getKey(s.getItem()).toString()); t.putByte("Count", (byte) 1); t.put("tag", s.getTag().copy());
            String as = t.toString();
            if (as.length() <= MAX_LOOK) by.put(Titles.id(s), as);
        }
        boolean news = false;
        for (Data.Build b : core.d.builds) if (b.led() && key.equals(b.game.key))
            for (Data.Goal g : b.goals) if (by.containsKey(g.item)) news |= core.look(g.name, by.get(g.item));
        if (news) core.save();
    }

    private Follow.Hut hut(IBuilding b, IBuilderWorkOrder o, BuildingResourcesModule m, List<ItemStack> wanted) {
        // counts what the builder has at hand; MineColonies itself does it only for a player who looks
        FriendlyByteBuf nowhere = new FriendlyByteBuf(Unpooled.buffer());
        try { m.serializeToView(nowhere); } finally { nowhere.release(); }
        List<Follow.Thing> things = new ArrayList<>();
        long left = 0;
        for (BuildingBuilderResource r : m.getNeededResources().values()) {
            ItemStack s = r.getItemStack();
            if (s.isEmpty() || r.getAmount() <= 0) continue;
            left += r.getAmount();
            if (things.size() >= MAX_THINGS) continue;
            int need = Math.min(MAX_COUNT, r.getAmount());
            things.add(new Follow.Thing(Titles.id(s), titles.of(s), need, Math.max(0, Math.min(need, r.getAvailable()))));
            wanted.add(s);
        }
        things.sort(Comparator.comparing(Follow.Thing::item));
        int all = o.getAmountOfResources(), progress = all <= 0 ? 0 : (int) Math.max(0, Math.min(100, 100 - left * 100 / all));
        return new Follow.Hut(at(b.getPosition()), at(o.getLocation()), o.getID(), Math.max(0, o.getTargetLevel()), o.getWorkOrderType().name(), title(o), progress, things,
                b.getAllAssignedCitizen().stream().map(x -> x.getName()).sorted().collect(Collectors.joining(", ")), b.getBuildingLevel());
    }

    private String title(IBuilderWorkOrder o) {
        // «Улучшение Хижина строителя», and on the next line «1 > 2»
        String name = titles.text(o.getDisplayName()).trim().split("\\s*\\n")[0];
        String what = o.getWorkOrderType() == WorkOrderType.UPGRADE ? " (до " + o.getTargetLevel() + " ур.)" : "";
        if (name.isEmpty()) name = "Стройка";
        return name.substring(0, Math.min(name.length(), 80 - what.length())) + what;
    }

    private void stock(IColony c, Data.Colony ours) {
        Level w = c.getWorld();
        Map<BlockPos, Map<String, Integer>> old = stores.getOrDefault(key(c), Map.of()), now = new HashMap<>();
        for (IBuilding h : c.getServerBuildingManager().getWareHouses()) for (BlockPos p : h.getContainers()) {
            if (now.containsKey(p)) continue;
            if (w.isLoaded(p)) now.put(p, contents(w.getBlockEntity(p)));
            else if (old.containsKey(p)) now.put(p, old.get(p));
        }
        stores.put(key(c), now);
        Map<String, Integer> sum = new HashMap<>();
        for (Map<String, Integer> m : now.values()) m.forEach((k, n) -> sum.merge(k, n, Integer::sum));
        if (sum.equals(core.stock.put(ours.id, sum))) return;
        core.d.v++; // seen by the players, but nothing to keep
    }
    private Map<String, Integer> contents(BlockEntity e) {
        // a double rack answers for both its halves, and both are in the list: take each half's own
        IItemHandler in = e == null ? null : e instanceof AbstractTileEntityRack r ? r.getInventory() : e.getCapability(ForgeCapabilities.ITEM_HANDLER).orElse(null);
        Map<String, Integer> out = new HashMap<>();
        for (int k = 0; in != null && k < in.getSlots(); k++) {
            ItemStack s = in.getStackInSlot(k);
            if (!s.isEmpty()) out.merge(Crafting.key(titles.of(s)), s.getCount(), Integer::sum);
        }
        return out;
    }
}
