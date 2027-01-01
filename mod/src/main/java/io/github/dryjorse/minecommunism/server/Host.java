package io.github.dryjorse.minecommunism.server;

import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import io.github.dryjorse.minecommunism.MineCommunism;
import io.github.dryjorse.minecommunism.Net;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ElytraItem;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.fml.ModList;

import java.io.IOException;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/** The checklist of the running server: its data, its clock and the players' requests. Everything runs on the server's thread. */
public final class Host {
    private static Host on;

    public static void init() {
        MinecraftForge.EVENT_BUS.addListener((ServerStartedEvent e) -> {
            try { on = new Host(e.getServer()); } catch (IOException | RuntimeException x) { MineCommunism.LOG.error("The checklist cannot start", x); }
        });
        MinecraftForge.EVENT_BUS.addListener((ServerStoppingEvent e) -> { if (on != null) on.save(); });
        MinecraftForge.EVENT_BUS.addListener((ServerStoppedEvent e) -> { Host h = on; on = null; if (h != null) { h.save(); h.vault.close(); } });
        MinecraftForge.EVENT_BUS.addListener((RegisterCommandsEvent e) -> e.getDispatcher().register(Commands.literal("colonychunks").requires(s -> s.hasPermission(2))
                .executes(x -> chunks(x.getSource(), null))
                .then(Commands.literal("on").executes(x -> chunks(x.getSource(), true)))
                .then(Commands.literal("off").executes(x -> chunks(x.getSource(), false)))));
        MinecraftForge.EVENT_BUS.addListener((ChunkEvent.Unload e) -> { if (on != null && on.borders != null && e.getLevel() instanceof ServerLevel w && e.getChunk() instanceof LevelChunk c) on.borders.left(w, c); });
        MinecraftForge.EVENT_BUS.addListener((EntityJoinLevelEvent e) -> { if (on != null && on.borders != null && !e.loadedFromDisk() && Calm.refuses(on.borders, e.getEntity())) e.setCanceled(true); });
        MinecraftForge.EVENT_BUS.addListener((LevelEvent.Save e) -> { if (on != null) on.save(); });
        MinecraftForge.EVENT_BUS.addListener((TickEvent.ServerTickEvent e) -> { if (on != null && e.phase == TickEvent.Phase.END) on.tick(); });
        MinecraftForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent e) -> { if (on != null && e.getEntity() instanceof ServerPlayer p) on.user(p); });
        MinecraftForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> { if (on != null) { on.watching.remove(e.getEntity().getUUID()); on.dressed.remove(e.getEntity().getUUID()); on.mapped.remove(e.getEntity().getUUID()); } });
    }

    private static final int SAVE_TICKS = 200, CALM_MS = 15_000;

    private final MinecraftServer server;
    private final Vault vault;
    private final Core core;
    private final Titles titles;
    private final Routes routes;
    private final MineColonies colonies;
    /** null: no MineColonies, or a version that cannot be read */
    private Chunks chunks;
    /** players with the window open */
    private final Set<UUID> watching = new HashSet<>();
    /** players whose game draws capes */
    private final Set<UUID> dressed = new HashSet<>();
    /** players whose map shows the colonies */
    private final Set<UUID> mapped = new HashSet<>();
    /** null: no MineColonies, or a version that cannot be read */
    private Borders borders;
    private final Capes capes;
    private JsonObject cloaks = new JsonObject();
    { cloaks.add("capes", new JsonObject()); }
    private long told;
    private int ticks;
    private boolean broken, warned, racksBroken;
    /** null: no MineColonies, or a version that cannot be read */
    private Workers workers;

    private Host(MinecraftServer server) throws IOException {
        this.server = server;
        vault = new Vault(server.getWorldPath(LevelResource.ROOT).resolve(MineCommunism.ID));
        core = new Core(vault.load());
        titles = new Titles(core);
        titles.bring(vault.names());
        capes = new Capes(core);
        routes = new Routes(core, capes);
        GameRecipes recipes = new GameRecipes(core, titles);
        core.layouts = r -> recipes.layout(r, server.overworld());
        core.choices.source = (name, have) -> recipes.variants(name, have, server.overworld());
        core.choices.helper = (colony, name) -> workers == null ? null : workers.helper(colony, name);
        colonies = ModList.get().isLoaded("minecolonies") ? new MineColonies(core, capes, new Follow(core, CALM_MS), titles, recipes) : null;
        chunks = colonies == null ? null : new Chunks(server);
        borders = colonies == null ? null : new Borders(server, core);
        workers = colonies == null ? null : new Workers(core, titles);
        if (!titles.ready()) MineCommunism.LOG.info("The checklist waits for Russian names: they come from the game of the first operator with the mod who joins");
    }

    private void save() { if (core.dirty) { core.dirty = false; vault.save(core.d); } }

    private Data.User user(ServerPlayer p) {
        Data.User u = core.meet(p.getGameProfile().getName());
        boolean admin = server.isSingleplayerOwner(p.getGameProfile()) || p.hasPermissions(2);
        if (u.admin != admin) { u.admin = admin; core.save(); }
        return u;
    }

    private void tick() {
        ticks++;
        if (ticks % 40 == 0 && colonies != null && !broken) look(ticks % 80 == 0, ticks % 400 == 0);
        if (ticks % 40 == 20 && colonies != null && !racksBroken) racks();
        if (ticks % 200 == 30 && workers != null) hands();
        if (chunks != null) hold();
        if (borders != null) land();
        if (borders != null && ticks % 10 == 3) Calm.look(server, borders);
        if (ticks % 10 == 5) nights();
        if (ticks % 10 == 7) capes();
        if (ticks % SAVE_TICKS == 0) save();
        if (ticks % 4 == 0 && told != core.d.v) {
            told = core.d.v;
            for (UUID id : watching) { ServerPlayer p = server.getPlayerList().getPlayer(id); if (p != null) Net.changed(p, told); }
        }
    }
    /** Tells the players when somebody's cape has changed: put on, taken off, another flag, joined or left a colony or the server. */
    private void capes() {
        Map<String, String> here = new TreeMap<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) here.put(p.getUUID().toString(), p.getGameProfile().getName());
        JsonObject now = new JsonObject();
        now.add("capes", capes.all(here)); now.add("packs", capes.packs(here)); capes.drawn(here, now);
        // wings take the place of the cloak, and nobody hides without it
        for (ServerPlayer p : server.getPlayerList().getPlayers()) if (p.getItemBySlot(EquipmentSlot.CHEST).getItem() instanceof ElytraItem) here.remove(p.getUUID().toString());
        now.add("hoods", capes.hoods(here));
        if (now.equals(cloaks)) return;
        cloaks = now;
        for (UUID id : dressed) { ServerPlayer p = server.getPlayerList().getPlayer(id); if (p != null) Net.capes(p); }
    }

    /** One sleeper is enough to skip the night, unless somebody here needs it: then everyone has to sleep. */
    private void nights() {
        List<String> awake = server.getPlayerList().getPlayers().stream().map(p -> core.byNick(p.getGameProfile().getName()))
                .filter(u -> u != null && Boolean.TRUE.equals(u.night)).map(u -> u.name).sorted().toList();
        GameRules.IntegerValue rule = server.getGameRules().getRule(GameRules.RULE_PLAYERS_SLEEPING_PERCENTAGE);
        int need = awake.isEmpty() ? 0 : 100;
        if (rule.get() != need) rule.set(need, server);
        if (awake.equals(core.awake)) return;
        core.awake = awake;
        core.d.v++; // seen by the players, but nothing to keep
        server.getPlayerList().broadcastSystemMessage(Component.literal(awake.isEmpty()
                ? "Ночь больше никому не нужна: чтобы её пропустить, достаточно одного спящего"
                : "Нужна ночь: " + String.join(", ", awake) + ". Чтобы её пропустить, спать должны все").withStyle(ChatFormatting.GOLD), false);
    }

    private void look(boolean builders, boolean stock) {
        try { colonies.look(builders, stock); }
        catch (RuntimeException | LinkageError e) {
            // another version of MineColonies: the rest of the checklist keeps working. Anything else may pass, so try again
            broken = e instanceof LinkageError;
            if (!warned) MineCommunism.LOG.error("Cannot read colonies from MineColonies", e);
            warned = true;
        }
    }

    /** The land of the colonies, for the maps of the players. */
    private void land() {
        try { if (borders.tick()) for (UUID id : mapped) { ServerPlayer p = server.getPlayerList().getPlayer(id); if (p != null) Net.borders(p); } }
        catch (RuntimeException | LinkageError e) { borders = null; MineCommunism.LOG.error("Cannot tell the borders of colonies from MineColonies", e); }
    }

    /** What the workers do themselves, for the players to see. */
    private void hands() {
        try { workers.look(); }
        catch (RuntimeException | LinkageError e) { workers = null; core.hands = Map.of(); core.d.v++; MineCommunism.LOG.error("Cannot tell what the workshops of MineColonies make", e); }
    }

    /** Colonies whose owner or officer is here go on working without anyone near. */
    private void hold() {
        try { chunks.tick(!Boolean.TRUE.equals(core.d.noChunks)); }
        catch (RuntimeException | LinkageError e) {
            MineCommunism.LOG.error("Cannot keep colonies loaded", e);
            chunks.release();
            chunks = null;
        }
    }
    private static int chunks(CommandSourceStack s, Boolean yes) {
        if (on == null || on.chunks == null) { s.sendFailure(Component.literal("Прогрузка колоний не работает: нет MineColonies или его версия не подошла")); return 0; }
        if (yes != null) { on.core.d.noChunks = yes ? null : true; on.core.save(); }
        s.sendSuccess(() -> Component.literal(Boolean.TRUE.equals(on.core.d.noChunks) ? "Прогрузка колоний выключена" : "Прогрузка колоний включена"), yes != null);
        for (String l : on.chunks.report()) s.sendSuccess(() -> Component.literal(l), false);
        return 1;
    }

    private void racks() {
        try { RackRecipes.clean(); }
        catch (RuntimeException | LinkageError e) { racksBroken = true; MineCommunism.LOG.error("Cannot mend the recipes of racks in MineColonies", e); }
    }

    // ---------- requests

    public record Answer(int code, JsonObject body) {}

    public static void watch(ServerPlayer p, boolean yes) { if (on != null) { if (yes) on.watching.add(p.getUUID()); else on.watching.remove(p.getUUID()); } }

    /** An operator may send big things. */
    public static boolean trusted(ServerPlayer p) { return on != null && on.user(p).admin; }

    public static Answer ask(ServerPlayer p, String method, String path, JsonObject body) {
        if (on == null) return refuse(503, "MineCommunism на сервере не запустился. Админу стоит посмотреть лог сервера.");
        try { return new Answer(200, on.answer(p, on.user(p), method, path, body)); }
        catch (Core.Refuse e) { return refuse(e.code, e.getMessage()); }
        catch (Exception e) {
            MineCommunism.LOG.error("{} {} of {}", method, path, p.getGameProfile().getName(), e);
            return refuse(500, "Ошибка на сервере");
        }
    }
    public static Answer refuse(int code, String message) {
        JsonObject o = new JsonObject();
        o.addProperty("error", message);
        return new Answer(code, o);
    }

    private JsonObject answer(ServerPlayer p, Data.User u, String method, String path, JsonObject body) {
        JsonObject o = new JsonObject();
        if (path.startsWith("/api/icons/") && method.equals("GET")) {
            byte[] png = vault.icon(path.substring("/api/icons/".length()));
            if (png == null) throw new Core.Refuse(404, "Нет картинки");
            o.addProperty("png", Base64.getEncoder().encodeToString(png));
            return o;
        }
        switch (method + " " + path) {
            case "GET /api/capes" -> { dressed.add(p.getUUID()); return cloaks; }
            case "GET /api/map" -> {
                if (borders == null) throw new Core.Refuse(404, "Границ колоний нет");
                mapped.add(p.getUUID()); return borders.now();
            }
            case "GET /api/hello" -> { o.addProperty("names", u.admin && titles.wanting()); return o; }
            case "POST /api/names" -> {
                admin(u);
                Map<String, String> names = new HashMap<>();
                for (var e : body.entrySet()) if (e.getValue() instanceof JsonPrimitive v && v.isString()) names.put(e.getKey(), v.getAsString());
                titles.bring(names);
                vault.names(titles.brought());
                return o;
            }
            default -> { return routes.handle(u, method, path, body); }
        }
    }
    private static void admin(Data.User u) { if (!u.admin) throw new Core.Refuse(403, "Это может только админ"); }
}
