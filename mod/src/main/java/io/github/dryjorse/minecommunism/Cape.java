package io.github.dryjorse.minecommunism;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.datafixers.util.Pair;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.CustomHeadLayer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ElytraItem;
import net.minecraft.world.level.block.entity.BannerPattern;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.RenderNameTagEvent;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

/** The long cloak of the player's colony with its flag on the back: it covers the whole body down to the feet and is open in front. Only a picture, no item. */
public final class Cape extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {

    // ---------- who wears what

    private static Map<UUID, List<Pair<Holder<BannerPattern>, DyeColor>>> worn = new HashMap<>();
    /** who would rather show the backpack */
    public static Set<UUID> packs = Set.of();
    /** who has the hood on: no name over the head, no mark on the map */
    public static Set<UUID> hoods = Set.of();
    private static int visit;

    /** flags drawn by the owners: by the text they came as, and who wears which */
    private static final Map<String, Flag.Picture> pictures = new HashMap<>();
    private static Map<UUID, Flag.Picture> drawn = Map.of();
    /** what the player is drawing now: they see it on their own cloak */
    private static Flag trialFlag; private static Flag.Picture trial;

    static void trial(Flag f) { trialFlag = f; if (f == null) return; if (trial == null) trial = new Flag.Picture(f); else trial.set(f); }
    static boolean trying() { return trialFlag != null; }
    static Flag.Picture trialPicture() { return trying() ? trial : null; }
    private static boolean trying(AbstractClientPlayer p) { return trying() && p == Minecraft.getInstance().player; }

    /** drawn: player → colony, drawings: colony → its flag */
    public static void draw(JsonObject who, JsonObject drawings) {
        Map<UUID, Flag.Picture> next = new HashMap<>();
        Set<String> used = new HashSet<>();
        for (var e : who.entrySet()) {
            JsonElement text = drawings.get(e.getValue().getAsString());
            if (text == null) continue;
            Flag.Picture p = pictures.get(text.getAsString());
            if (p == null) {
                Flag f = Flag.of(text.getAsString());
                if (f == null) continue;
                pictures.put(text.getAsString(), p = new Flag.Picture(f));
            }
            used.add(text.getAsString());
            next.put(UUID.fromString(e.getKey()), p);
        }
        drawn = next;
        pictures.entrySet().removeIf(e -> { if (used.contains(e.getKey())) return false; e.getValue().free(); return true; });
    }

    static void forget() { visit++; worn = new HashMap<>(); packs = Set.of(); hoods = Set.of(); draw(new JsonObject(), new JsonObject()); trial(null); FlagScreen.forget(); }
    /** Asks the server; from then on it also tells about every change. */
    static void fetch() {
        if (!Api.present()) return;
        int at = visit;
        Api.ask("GET", "/api/capes", null).thenAccept(o -> Minecraft.getInstance().execute(() -> { if (at != visit) return;
            accept(o.getAsJsonObject("capes"));
            packs = ids(o, "packs"); hoods = ids(o, "hoods");
            draw(o.has("drawn") ? o.getAsJsonObject("drawn") : new JsonObject(), o.has("drawings") ? o.getAsJsonObject("drawings") : new JsonObject());
        }));
    }
    private static Set<UUID> ids(JsonObject o, String name) {
        Set<UUID> all = new HashSet<>();
        if (o.has(name)) for (JsonElement x : o.getAsJsonArray(name)) all.add(UUID.fromString(x.getAsString()));
        return all;
    }
    /** The key: puts the hood on or takes it off. */
    static void hood() {
        var me = Minecraft.getInstance().player;
        if (me == null) return;
        boolean on = !hoods.contains(me.getUUID());
        if (on && wings()) { me.displayClientMessage(Component.literal(WINGS), true); return; }
        Api.ask("PATCH", "/api/me", Map.of("hood", on)).whenComplete((o, e) -> Minecraft.getInstance().execute(() ->
                me.displayClientMessage(Component.literal(e != null ? Api.failure(e).getMessage() : on ? HOOD_ON : HOOD_OFF), true)));
    }
    /** Wings take the place of the cloak, and there is no hood without it. */
    static boolean wings() { var me = Minecraft.getInstance().player; return me != null && me.getItemBySlot(EquipmentSlot.CHEST).getItem() instanceof ElytraItem; }
    static final String WINGS = "С элитрами плаща и капюшона нет: ник и метка на карте видны";
    static final String HOOD_ON = "Капюшон надет: ник над головой и метка на карте скрыты", HOOD_OFF = "Капюшон снят: вас снова видно по нику и на карте";

    static void name(RenderNameTagEvent e) {
        if (e.getEntity() instanceof AbstractClientPlayer p && hoods.contains(p.getUUID())) e.setResult(Event.Result.DENY);
    }
    /** What the map is about to show, without those in hoods. Its things are known only by the name of the player's id. */
    public static List<?> unmasked(List<?> players) {
        if (hoods.isEmpty() || players.isEmpty()) return players;
        List<Object> out = new ArrayList<>();
        for (Object o : players) try { if (!hoods.contains(UUID.fromString((String) o.getClass().getField("entityId").get(o)))) out.add(o); }
        catch (ReflectiveOperationException | RuntimeException x) { out.add(o); }
        return out;
    }
    public static void accept(JsonObject capes) {
        Map<UUID, List<Pair<Holder<BannerPattern>, DyeColor>>> next = new HashMap<>();
        for (var e : capes.entrySet()) {
            List<Pair<Holder<BannerPattern>, DyeColor>> layers = new ArrayList<>();
            for (JsonElement x : e.getValue().getAsJsonArray()) {
                JsonArray one = x.getAsJsonArray();
                Holder<BannerPattern> p = BannerPattern.byHash(one.get(0).getAsString());
                if (p != null) layers.add(Pair.of(p, DyeColor.byId(one.get(1).getAsInt())));
            }
            if (layers.isEmpty()) layers.add(Pair.of(BannerPattern.byHash("b"), DyeColor.WHITE));
            next.put(UUID.fromString(e.getKey()), layers);
        }
        worn = next;
    }

    // ---------- when it is seen

    private static Method backpack;
    /** The game's own cape; hidden while ours is on. */
    private static java.lang.reflect.Field cloak;

    static void layers(EntityRenderersEvent.AddLayers e) {
        covered.clear();
        for (String skin : e.getSkins()) {
            LivingEntityRenderer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> r = e.getSkin(skin);
            if (r != null) r.addLayer(new Cape(r, skin.equals("slim")));
        }
        try { cloak = ObfuscationReflectionHelper.findField(PlayerModel.class, "f_103373_"); }
        catch (RuntimeException x) { MineCommunism.LOG.warn("The game's own capes stay visible under ours: {}", x.toString()); }
        if (ModList.get().isLoaded("travelersbackpack")) try {
            backpack = Class.forName("com.tiviacz.travelersbackpack.capability.CapabilityUtils").getMethod("isWearingBackpack", net.minecraft.world.entity.player.Player.class);
        } catch (ReflectiveOperationException | LinkageError x) { MineCommunism.LOG.warn("Cannot tell who wears a backpack: {}", x.toString()); }
    }
    static void before(RenderPlayerEvent.Pre e) {
        if (covered.add(e.getRenderer())) cover(e.getRenderer());
        // the game makes every part visible again before each player
        if (cloak == null || !(e.getEntity() instanceof AbstractClientPlayer p) || !seen(p)) return;
        try { ((ModelPart) cloak.get(e.getRenderer().getModel())).visible = false; } catch (IllegalAccessException x) { cloak = null; }
    }

    private static boolean seen(AbstractClientPlayer p) {
        if (!worn.containsKey(p.getUUID()) && !trying(p) || p.isInvisible() || p.isSpectator() || p.isSleeping()) return false;
        if (p.getItemBySlot(EquipmentSlot.CHEST).getItem() instanceof ElytraItem) return false;
        if (backpack != null && packs.contains(p.getUUID()) && !hoods.contains(p.getUUID())) try { return !(boolean) backpack.invoke(null, p); }
        catch (ReflectiveOperationException x) { backpack = null; MineCommunism.LOG.warn("Cannot tell who wears a backpack", x); }
        return true;
    }

    public static boolean cloaked(LivingEntity e) { return e instanceof AbstractClientPlayer p && seen(p); }
    public static boolean hooded(LivingEntity e) { return cloaked(e) && hoods.contains(e.getUUID()); }

    private static final Set<Object> covered = Collections.newSetFromMap(new WeakHashMap<>());
    /** The backpack is drawn by its own mod; under a cape it is left out. So is a pumpkin or a skull under a hood. */
    @SuppressWarnings({"unchecked", "rawtypes"}) private static void cover(PlayerRenderer r) {
        try {
            List<RenderLayer> layers = (List<RenderLayer>) ObfuscationReflectionHelper.findField(LivingEntityRenderer.class, "f_115291_").get(r);
            for (int i = 0; i < layers.size(); i++) {
                RenderLayer theirs = layers.get(i);
                boolean onHead = theirs instanceof CustomHeadLayer;
                if (onHead || theirs.getClass().getName().startsWith("com.tiviacz.travelersbackpack.")) layers.set(i, new RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>>(r) {
                    @Override public void render(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer p, float limb, float limbAmount, float partial, float age, float yaw, float pitch) {
                        if (onHead ? !hooded(p) : !seen(p)) theirs.render(pose, buffers, light, p, limb, limbAmount, partial, age, yaw, pitch);
                    }
                });
            }
        } catch (ReflectiveOperationException | RuntimeException x) { MineCommunism.LOG.warn("Backpacks stay visible under capes, and what is on the head under hoods: {}", x.toString()); }
    }

    /** Under a cloak nobody swings their arms widely: most of what walking adds to them is taken back. A blow or a drawn bow stays as it is. */
    public static void calm(PlayerModel<?> m, AbstractClientPlayer p, float limb, float amount) {
        if (m.swimAmount > 0 || !seen(p)) return;
        if (!p.isPassenger()) { m.rightLeg.xRot *= 0.55f; m.leftLeg.xRot *= 0.55f; } // shorter steps
        if (m.leftArmPose.isTwoHanded() || m.rightArmPose.isTwoHanded()) return;
        m.rightArm.xRot -= Mth.cos(limb * 0.6662f + Mth.PI) * amount * CALM * swing(m.rightArmPose);
        m.leftArm.xRot -= Mth.cos(limb * 0.6662f) * amount * CALM * swing(m.leftArmPose);
    }
    private static final float CALM = 0.85f;
    /** how much of the walking the game leaves to an arm that holds something */
    private static float swing(HumanoidModel.ArmPose pose) {
        return switch (pose) { case EMPTY -> 1; case ITEM, BLOCK -> 0.5f; default -> 0; };
    }

    // ---------- drawing. Sizes in the model's pixels: the body is 8 wide, 12 high and 4 thick, the feet are at 24; y goes down, z to the back

    /** columns from the left edge of the slit around the back to the right one; the flag takes FLAG of them on each side of the middle */
    private static final int WRAP = 8, FLAG = 5, MID = WRAP + FLAG, COLS = 2 * MID, ROWS = 14, FLAG_TOP = 2, FLAG_END = 12, FAR = 20;
    private static final float LENGTH = 23f, THICK = 0.35f, STEP = LENGTH / (ROWS - 1);

    private final boolean slim;
    private Cape(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> r, boolean slim) { super(r); this.slim = slim; }

    // one player is drawn at a time, so the points are kept between frames instead of being made anew
    private final float[][][] out = new float[ROWS + 1][COLS + 1][3], in = new float[ROWS + 1][COLS + 1][3], normal = new float[ROWS + 1][COLS + 1][3];

    @Override public void render(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer p, float limb, float limbAmount, float partial, float age, float yaw, float pitch) {
        if (!seen(p)) return;
        List<Pair<Holder<BannerPattern>, DyeColor>> flag = worn.getOrDefault(p.getUUID(), List.of());
        Flag.Picture own = trying(p) ? trial : drawn.get(p.getUUID());
        shape(p, partial, age);

        pose.pushPose();
        getParentModel().body.translateAndRotate(pose);
        pose.scale(1 / 16f, 1 / 16f, 1 / 16f);
        Pen pen = new Pen(pose.last().pose(), pose.last().normal(), light, LivingEntityRenderer.getOverlayCoords(p, 0));
        float[] left = out[1][0], right = out[1][COLS];
        float bx = (left[0] + right[0]) / 2, by = left[1] + (p.isCrouching() ? 2.1f : 1), bz = Math.min(left[2], right[2]);
        // far away nobody sees every fold
        int step = p.distanceToSqr(Minecraft.getInstance().gameRenderer.getMainCamera().getPosition()) > FAR * FAR ? 2 : 1;
        pen.place(out, step, true); pen.place(in, step, true); pen.place(normal, step, false);

        // of every square only one side is seen from here; the picture in the inventory is drawn from another place, there both go in
        boolean flat = p == Minecraft.getInstance().player && Minecraft.getInstance().screen != null;
        for (int r = 0; r < ROWS; r += step) for (int c = 0; c < COLS; c += step) {
            float[] o = out[r][c], a = normal[r][c], b = normal[r + step][c + step];
            float nx = a[0] + b[0], ny = a[1] + b[1], nz = a[2] + b[2], look = nx * o[0] + ny * o[1] + nz * o[2];
            float slant = 0.35f * Mth.sqrt((nx * nx + ny * ny + nz * nz) * (o[0] * o[0] + o[1] * o[1] + o[2] * o[2]));
            facing[r][c] = flat || Math.abs(look) < slant ? 0 : look < 0 ? 1 : -1;
        }

        float[] ground = own != null ? own.ground : flag.get(0).getSecond().getTextureDiffuseColors();
        pen.to(ModelBakery.BANNER_BASE.buffer(buffers, RenderType::entitySolid));
        pen.colour(ground, 1); cloth(pen, out, 1, step);
        pen.colour(ground, 0.6f); cloth(pen, in, -1, step); edges(pen, step);
        pen.colour(GOLD, 1); pen.box(bx - 1.3f, by - 0.9f, bz - 0.55f, bx + 1.3f, by + 0.9f, bz + 0.4f);
        if (own != null) {
            pen.to(buffers.getBuffer(RenderType.entityNoOutline(own.id)));
            pen.colour(PLAIN, 1);
            picture(pen, step);
        } else for (int i = 1; i < flag.size(); i++) {
            var key = flag.get(i).getFirst().unwrapKey();
            if (key.isEmpty()) continue;
            pen.to(Sheets.getBannerMaterial(key.get()).buffer(buffers, RenderType::entityNoOutline));
            pen.colour(flag.get(i).getSecond().getTextureDiffuseColors(), 1);
            picture(pen, step);
        }
        pose.popPose();
        if (hoods.contains(p.getUUID())) {
            pose.pushPose();
            pose.scale(1 / 16f, 1 / 16f, 1 / 16f);
            hood(new Pen(pose.last().pose(), pose.last().normal(), light, LivingEntityRenderer.getOverlayCoords(p, 0)), buffers, ground);
            pose.popPose();
        }
    }

    private static final float[] PLAIN = {1, 1, 1};
    private void picture(Pen pen, int step) {
        for (int r = FLAG_TOP; r < FLAG_END; r += step) for (int c = MID - FLAG; c < MID + FLAG; c += step) if (facing[r][c] >= 0) pen.patch(out, normal, shade, r, c, step, 1, true);
    }

    // ---------- the hood: arches from the rim over the face to the seam at the back; the lower ends stay at the neck while the head turns

    private static final int ARCHES = 8, BENDS = 16;
    /** of every arch: how far back, half the width, the top */
    private static final float[][] ARCH = {{-6f, 5f, -9.3f}, {-4.6f, 5.5f, -9.9f}, {-1f, 5.8f, -10.2f}, {2.6f, 5.8f, -10.1f}, {5f, 5.4f, -9.8f}, {6.7f, 4.3f, -8.8f}, {8f, 2.6f, -7.4f}, {8.6f, 1.1f, -6.3f}, {8.7f, 0, -5.6f}};
    private final float[][][] hoodOut = new float[ARCHES + 1][BENDS + 1][3], hoodIn = new float[ARCHES + 1][BENDS + 1][3], hoodWay = new float[ARCHES + 1][BENDS + 1][3];

    private void hood(Pen pen, MultiBufferSource buffers, float[] ground) {
        ModelPart head = getParentModel().head;
        // after sleep, for one, the game's head may be whole turns away from the body: the head itself looks the same, a part of the turn does not
        float headTurn = Mth.wrapDegrees(head.yRot * Mth.RAD_TO_DEG) * Mth.DEG_TO_RAD, headUp = Mth.wrapDegrees(head.xRot * Mth.RAD_TO_DEG) * Mth.DEG_TO_RAD;
        for (int a = 0; a <= ARCHES; a++) for (int c = 0; c <= BENDS; c++) {
            float half = ARCH[a][1], top = ARCH[a][2], z = ARCH[a][0], mid = Math.min(-3.6f, top + half);
            float u = 2f * c / BENDS - 1, x, y, low = 0;
            if (Math.abs(u) <= 0.5f) {
                float w = u * Mth.PI, s = Mth.sin(w), k = Mth.cos(w), q = (float) Math.pow(Math.pow(Math.abs(s), 3.4) + Math.pow(Math.abs(k), 3.4), -1 / 3.4);
                x = s * q * half; y = mid - k * q * (mid - top);
            } else {
                low = (Math.abs(u) - 0.5f) * 2;
                x = Math.signum(u) * half * (1 - 0.14f * low * low); y = Mth.lerp(low, mid, 0.9f); z *= 1 - (z < 0 ? 0.34f : 0.42f) * low * low;
            }
            float with = 1 - 0.75f * low * low, up = headUp * with, turn = headTurn * with;
            float y1 = y * Mth.cos(up) - z * Mth.sin(up), z1 = y * Mth.sin(up) + z * Mth.cos(up);
            float[] o = hoodOut[a][c];
            o[0] = head.x + x * Mth.cos(turn) + z1 * Mth.sin(turn); o[1] = head.y + y1; o[2] = head.z - x * Mth.sin(turn) + z1 * Mth.cos(turn);
        }
        ways(hoodOut, hoodIn, hoodWay, ARCHES, BENDS, 0.4f);
        // the seam at the back is one point and looks where all around it look
        float vx = 0, vy = 0, vz = 0;
        for (float[] v : hoodWay[ARCHES - 1]) { vx += v[0]; vy += v[1]; vz += v[2]; }
        float vl = Math.max(0.001f, Mth.sqrt(vx * vx + vy * vy + vz * vz));
        for (float[] v : hoodWay[ARCHES]) { v[0] = vx / vl; v[1] = vy / vl; v[2] = vz / vl; }
        pen.place(hoodOut, 1, true); pen.place(hoodIn, 1, true); pen.place(hoodWay, 1, false);
        pen.to(ModelBakery.BANNER_BASE.buffer(buffers, RenderType::entitySolid));
        for (int side = 1; side >= -1; side -= 2) {
            pen.colour(ground, side > 0 ? 1 : 0.62f);
            float[][][] at = side > 0 ? hoodOut : hoodIn;
            for (int a = 0; a < ARCHES; a++) for (int c = 0; c < BENDS; c++) for (int i = 0; i < 4; i++) {
                int j = side > 0 ? i : 3 - i, r = a + j / 2, k = c + (j == 1 || j == 2 ? 1 : 0);
                pen.point(at[r][k], Mth.lerp(k / (float) BENDS, 3 / 64f, 19 / 64f), Mth.lerp(r / (float) ARCHES, 3 / 64f, 39 / 64f), hoodWay[r][k], side, side < 0 ? Math.max(0.4f, 1 - 0.22f * r) : r == 0 ? 0.86f : 1); // deeper inside it is darker
            }
        }
        pen.colour(ground, 0.8f);
        Vector3f front = pen.turned(0, 0, -1);
        for (int c = 0; c < BENDS; c++) pen.sides(hoodOut[0][c], hoodIn[0][c], hoodIn[0][c + 1], hoodOut[0][c + 1], front);

        // the face is in the shade: deep under the edge of the hood, almost none at the chin
        float up = head.xRot, turn = head.yRot;
        for (int r = 0; r <= VEIL; r++) for (int c = 0; c <= VEIL; c++) {
            float down = r / (float) VEIL, across = 2f * c / VEIL - 1, x = across * 4.55f, y = Mth.lerp(down, -8.55f, 0.55f), z = -4.65f;
            float y1 = y * Mth.cos(up) - z * Mth.sin(up), z1 = y * Mth.sin(up) + z * Mth.cos(up);
            float[] o = veil[r][c];
            o[0] = head.x + x * Mth.cos(turn) + z1 * Mth.sin(turn); o[1] = head.y + y1; o[2] = head.z - x * Mth.sin(turn) + z1 * Mth.cos(turn);
            o[3] = Math.min(0.72f, 0.08f + 0.56f * smooth(0.95f, 0.05f, down) + 0.3f * across * across * across * across) * smooth(1, 0.8f, down);
        }
        pen.place(veil, 1, true);
        pen.to(buffers.getBuffer(RenderType.entityTranslucent(SHADE)));
        for (int r = 0; r < VEIL; r++) for (int c = 0; c < VEIL; c++) {
            pen.dark(veil[r][c], front); pen.dark(veil[r][c + 1], front); pen.dark(veil[r + 1][c + 1], front); pen.dark(veil[r + 1][c], front);
        }
    }
    private static final int VEIL = 10;
    private final float[][][] veil = new float[VEIL + 1][VEIL + 1][4];
    private static final ResourceLocation SHADE = new ResourceLocation("textures/misc/white.png");

    /** An arm or a leg as the body sees it: where it begins and where it points. */
    private static final class Limb {
        float x, y, z, dx, dy, dz;
        void of(ModelPart part, ModelPart body) {
            float px = part.x - body.x, py = part.y - body.y, pz = part.z - body.z;
            float vx = -Mth.cos(part.xRot) * Mth.sin(part.zRot), vy = Mth.cos(part.xRot) * Mth.cos(part.zRot), vz = Mth.sin(part.xRot);
            float c = Mth.cos(body.xRot), s = Mth.sin(body.xRot);
            x = px; y = c * py + s * pz; z = c * pz - s * py;
            dx = vx; dy = c * vy + s * vz; dz = c * vz - s * vy;
        }
        /** The corners of the shoulder: how high it reaches and how far to the front and to the back. */
        float top, front, rear;
        void corners(ModelPart part, ModelPart body, float left, float right, float thick) {
            top = 0; front = 0; rear = 0;
            float bc = Mth.cos(body.xRot), bs = Mth.sin(body.xRot);
            for (int i = 0; i < 8; i++) {
                float cx = (i & 1) == 0 ? left - thick : right + thick, cy = (i & 4) == 0 ? -2 - thick : 2.5f, cz = (i & 2) == 0 ? -2 - thick : 2 + thick;
                // as the game turns a part: around x, then y, then z
                float y1 = cy * Mth.cos(part.xRot) - cz * Mth.sin(part.xRot), z1 = cy * Mth.sin(part.xRot) + cz * Mth.cos(part.xRot);
                float x2 = cx * Mth.cos(part.yRot) + z1 * Mth.sin(part.yRot), z2 = z1 * Mth.cos(part.yRot) - cx * Mth.sin(part.yRot);
                float y3 = x2 * Mth.sin(part.zRot) + y1 * Mth.cos(part.zRot);
                float py = part.y + y3 - body.y, pz = part.z + z2 - body.z, h = bc * py + bs * pz, d = bc * pz - bs * py;
                top = Math.min(top, h); front = Math.min(front, d); rear = Math.max(rear, d);
            }
        }
        /** How far a raised limb has left the cloak: 0 hangs, 1 sticks out. */
        float raised() { return smooth(0.8f, 0.45f, dy); }
    }
    private final Limb[] limbs = {new Limb(), new Limb(), new Limb(), new Limb()};

    private static float smooth(float from, float to, float v) { float t = Mth.clamp((v - from) / (to - from), 0, 1); return t * t * (3 - 2 * t); }

    /**
     * Where every point of the cloak is now. It hangs from the shoulders around the whole body; the back lags behind the player as the
     * game's own cape does, arms and legs push the cloth from inside, and a raised arm throws its side open.
     */
    private void shape(AbstractClientPlayer p, float partial, float age) {
        // how much thicker than the body things are: the arms have only the sleeves of the skin, their armour is left out; the breastplate, the leggings and the boots stay
        float sleeve = 0.25f, torso = p.getItemBySlot(EquipmentSlot.CHEST).isEmpty() ? 0.25f : 0.85f, thigh = p.getItemBySlot(EquipmentSlot.LEGS).isEmpty() ? 0.25f : 0.55f, boot = p.getItemBySlot(EquipmentSlot.FEET).isEmpty() ? thigh : 1.05f;
        double dx = Mth.lerp(partial, p.xCloakO, p.xCloak) - Mth.lerp(partial, p.xo, p.getX());
        double dy = Mth.lerp(partial, p.yCloakO, p.yCloak) - Mth.lerp(partial, p.yo, p.getY());
        double dz = Mth.lerp(partial, p.zCloakO, p.zCloak) - Mth.lerp(partial, p.zo, p.getZ());
        float turn = Mth.rotLerp(partial, p.yBodyRotO, p.yBodyRot) * Mth.DEG_TO_RAD;
        double fx = Mth.sin(turn), fz = -Mth.cos(turn);
        float back = Mth.clamp((float) (dx * fx + dz * fz), 0, 1.4f), side = Mth.clamp((float) (dx * fz - dz * fx), -0.6f, 0.6f), up = Mth.clamp((float) dy, 0, 2.2f);
        boolean lying = p.getPose() == Pose.SWIMMING || p.getPose() == Pose.FALL_FLYING, riding = p.isPassenger(), low = p.isCrouching();
        if (lying || riding) { back *= 0.2f; up *= 0.2f; }
        float wind = Mth.clamp(back + up * 0.6f, 0, 1.2f);
        float t = age * 0.08f + (p.getId() * 37 % 100), rush = age * 0.5f + p.getId(); // everybody waves in their own time

        PlayerModel<AbstractClientPlayer> m = getParentModel();
        limbs[0].of(m.rightArm, m.body); limbs[1].of(m.leftArm, m.body); limbs[2].of(m.rightLeg, m.body); limbs[3].of(m.leftLeg, m.body);
        float arm0 = slim ? -2 : -3;
        limbs[0].corners(m.rightArm, m.body, arm0, 1, sleeve); limbs[1].corners(m.leftArm, m.body, -1, -arm0, sleeve);
        float w = (slim ? 7.9f : 8.8f) + sleeve;

        for (int c = 0; c <= COLS; c++) {
            int k = c - MID, sign = k < 0 ? -1 : 1, n = Math.abs(k); // negative x is the player's right
            Limb arm = limbs[k < 0 ? 0 : 1];
            float open = Math.max(arm.raised(), riding ? 0.75f : Mth.clamp(back - 0.25f, 0, 1) * 0.1f);
            // over the back one shoulder passes into the other
            float mix = Mth.clamp((k + FLAG) / (2f * FLAG), 0, 1), top = Math.max(-3.4f, Mth.lerp(mix, limbs[0].top, limbs[1].top)) - 0.6f;
            float front = Math.max(3.3f + sleeve, 1.5f - arm.front), rear = Math.max(3.3f + sleeve, 0.9f + Mth.lerp(mix, limbs[0].rear, limbs[1].rear));
            float px = 0, py = 0, pz = 0, ox = 0, oz = 0, behind = 0, dip = 0;
            for (int r = 0; r <= ROWS; r++) {
                float s = Math.max(0, r - 1) / (float) (ROWS - 1);
                if (r <= 1 || open > 0) { // the ring this column hangs from; an open side slips off to the back below the shoulder
                    float a = r == 0 ? 4.7f : w, b = r == 0 ? 4.4f : front, ring, flagHalf = r == 0 ? 2.6f : 5f;
                    if (n <= FLAG) ring = (float) Math.asin(flagHalf * n / FLAG / a);
                    else {
                        float first = (float) Math.asin(flagHalf / a), last = Mth.PI - (float) Math.asin((r == 0 ? 1.1f : 0.8f) / a);
                        last = Mth.lerp(open * smooth(0, 0.16f, s), last, 1.12f);
                        ring = Mth.lerp((n - FLAG) / (float) WRAP, first, last);
                    }
                    // a rounded rectangle, not an ellipse: the shoulders have corners
                    if (r > 0 && Mth.cos(ring) > 0) b = rear;
                    float sx = Mth.sin(ring) * a, sz = Mth.cos(ring) * b, corner = r == 0 ? 4 : 7, q = (float) Math.pow(Math.pow(Math.abs(sx) / a, corner) + Math.pow(Math.abs(sz) / b, corner), -1 / corner);
                    float x = sx * q * sign, z = sz * q;
                    float nx = x / a * Math.abs(x / a), nz = z / b * Math.abs(z / b), len = Mth.sqrt(nx * nx + nz * nz);
                    ox = nx / len; oz = nz / len; behind = (1 + oz) / 2;
                    if (r <= 1) { px = x; pz = z; // between the shoulders the cloth lies low, or it would cut into a helmet
                        float chin = low ? 0 : smooth(5.8f, 4.5f, Math.abs(x)) * smooth(-1.5f, -3, z); // in front it passes under the chin, or it would come out of the mouth
                        if (r == 0) pz = Mth.lerp(chin, z, -3.95f);
                        py = Math.min(Mth.lerp(r == 0 ? smooth(4, 7, n) : smooth(2, 4, n), -sleeve - 0.15f, top), -0.55f) - (r == 0 ? 0.15f : 0);
                        dip = chin * ((r == 0 ? 0.05f : 0.3f) - py); }
                    else { px += x - ringX[c]; pz += z - ringZ[c]; }
                    ringX[c] = x; ringZ[c] = z;
                }
                if (r > 1) {
                    float tilt = 7 + 3 * Math.abs(ox) + behind * back * 40 + up * 26 + (1.4f + 1.6f * s) * Mth.sin(t - s * 2.4f + n * 0.5f) + 11 * wind * s * (0.35f + behind) * Mth.sin(rush - s * 4.6f + k * 0.35f);
                    if (oz < 0) tilt = Math.max(1, tilt + back * 14 * oz * s); // the wind presses the front to the body
                    if (riding && s > 0.4f) tilt = Mth.lerp(behind * behind * behind, 10, 72);
                    tilt = Math.min(tilt, 62) * Mth.DEG_TO_RAD;
                    float run = Mth.sin(tilt) * STEP, drop = Mth.cos(tilt) * STEP;
                    px += ox * run + side * 0.5f * s * STEP; pz += oz * run; py += drop;
                    if (low && s > 0.2f) pz -= 0.5f * drop; // the body leans, the cloth hangs
                }
                // the slit widens towards the feet
                float x = px, z = pz;
                if (n == MID && r > 0) x += sign * 1.7f * s * (1 - open); else if (n == MID - 1) x += sign * 0.7f * s * (1 - open);
                float free = z, freeX = x, tight = 0;
                if (r > 1 && py < 15.5f && Math.abs(x) < 6) { // the body itself
                    float want = (oz < 0 ? -1 : 1) * (2.6f + torso);
                    if (oz < 0 ? want < z : want > z) { tight = smooth(6, 4.2f, Math.abs(x)); z = Mth.lerp(tight, z, want); }
                }
                for (int i = 0; i < 4 && r > 1; i++) {
                    Limb l = limbs[i];
                    if (l.dy < 0.35f) continue;
                    float along = (py - l.y) / l.dy;
                    if (along < -2 || along > 15) continue;
                    float cx = l.x + l.dx * along + (i == 0 ? -1 : i == 1 ? 1 : 0), cz = l.z + l.dz * along, near = smooth(4.8f, 2.4f, Math.abs(x - cx)) * (1 - l.raised()) * smooth(15, 11.5f, along);
                    float legs = Mth.lerp(smooth(4, 7, along), thigh, boot), half = 2 + (i < 2 ? sleeve : legs), want = cz + (oz < 0 ? -1 : 1) * (half + 0.6f);
                    if (oz < 0 ? want < z : want > z) { z = Mth.lerp(near, z, want); tight = Math.max(tight, near); }
                    // and to the side
                    if (Math.abs(ox) < 0.35f || (i % 2 == 0) != (k < 0)) continue;
                    float wide = cx + sign * ((slim && i < 2 ? 1.5f : 2) + (i < 2 ? sleeve : legs) + 0.6f), close = smooth(half + 2.2f, half, Math.abs(z - cz)) * (1 - l.raised()) * smooth(15, 11.5f, along);
                    if (wide * sign > x * sign) { x = Mth.lerp(close, x, wide); tight = Math.max(tight, close); }
                }
                // folds, deeper towards the hem
                float wave = Mth.cos(n * 1.75f + 0.4f * Mth.sin(t * 0.7f + sign));
                shade[r][c] = r == 0 ? 0.8f : 1 - (0.06f + 0.16f * s) * (1 - wave) / 2 * (n <= FLAG ? 0.6f : 1); // it is darker inside a fold
                float fold = r == 0 ? 0 : (0.15f + 0.85f * s) * wave * (n <= FLAG ? 0.6f : 1);
                if (fold < 0) fold *= 1 - tight; // no fold goes into what presses from inside
                float[] o = out[r][c];
                o[0] = freeX + ox * fold; o[1] = py + (r <= 1 ? dip : r == 2 ? dip * 0.4f : 0); o[2] = free + oz * fold;
                push[r] = z - free; pushX[r] = x - freeX;
            }
            // what presses from inside is felt a little above and below too, or the flag would break there
            for (int r = 1; r <= ROWS; r++) {
                out[r][c][2] += soft(push, r); out[r][c][0] += soft(pushX, r);
            }
        }
        ways(out, in, normal, ROWS, COLS, THICK);
    }
    private static float soft(float[] push, int r) {
        float soft = (push[Math.max(0, r - 2)] + 2 * push[r - 1] + 3 * push[r] + 2 * push[Math.min(ROWS, r + 1)] + push[Math.min(ROWS, r + 2)]) / 9;
        return Math.abs(soft) > Math.abs(push[r]) * 0.95f ? soft : push[r] * 0.95f;
    }
    /** Where every point looks, and the lining a little under it. */
    private static void ways(float[][][] out, float[][][] in, float[][][] normal, int rows, int cols, float thick) {
        for (int r = 0; r <= rows; r++) for (int c = 0; c <= cols; c++) { // the normal is across both threads of the cloth
            float[] a = out[r][Math.max(0, c - 1)], b = out[r][Math.min(cols, c + 1)], e = out[Math.max(0, r - 1)][c], g = out[Math.min(rows, r + 1)][c], o = out[r][c], i = in[r][c], v = normal[r][c];
            float ax = b[0] - a[0], ay = b[1] - a[1], az = b[2] - a[2], gx = g[0] - e[0], gy = g[1] - e[1], gz = g[2] - e[2];
            float nx = ay * gz - az * gy, ny = az * gx - ax * gz, nz = ax * gy - ay * gx, len = Math.max(1e-4f, Mth.sqrt(nx * nx + ny * ny + nz * nz));
            v[0] = nx / len; v[1] = ny / len; v[2] = nz / len;
            for (int j = 0; j < 3; j++) i[j] = o[j] - v[j] * thick;
        }
    }
    /** 1: seen from outside, -1: from inside, 0: hard to tell */
    private final int[][] facing = new int[ROWS][COLS];
    private final float[] push = new float[ROWS + 1], pushX = new float[ROWS + 1];
    private final float[][] shade = new float[ROWS + 1][COLS + 1];
    private final float[] ringX = new float[COLS + 1], ringZ = new float[COLS + 1];

    // the cloth of a banner takes a part of its picture
    private static final float U0 = 1 / 64f, U1 = 21 / 64f, V0 = 1 / 64f, V1 = 41 / 64f;
    /** the plain cloth keeps away from the edges of the picture */
    private static float plainV(int r) { return Mth.lerp(r / (float) ROWS, 3 / 64f, 39 / 64f); }
    private static float plainU(int c) { return Mth.lerp(c / (float) COLS, 3 / 64f, 19 / 64f); }
    private static float v(int r) { return Mth.lerp(Mth.clamp((r - FLAG_TOP) / (float) (FLAG_END - FLAG_TOP), 0, 1), V0, V1); }
    private static float u(int c) { return Mth.lerp(Mth.clamp((c - MID + FLAG) / (2f * FLAG), 0, 1), U1, U0); }

    private void cloth(Pen pen, float[][][] at, int facing, int step) {
        for (int r = 0; r < ROWS; r += step) for (int c = 0; c < COLS; c += step) if (this.facing[r][c] != -facing) pen.patch(at, normal, shade, r, c, step, facing, false);
    }
    private void edges(Pen pen, int step) {
        Vector3f front = pen.turned(0, 0, -1), down = pen.turned(0, 1, 0);
        for (int r = 0; r < ROWS; r += step) for (int c = 0; c <= COLS; c += COLS) pen.sides(out[r][c], in[r][c], in[r + step][c], out[r + step][c], front);
        for (int c = 0; c < COLS; c += step) pen.sides(out[ROWS][c + step], out[ROWS][c], in[ROWS][c], in[ROWS][c + step], down);
    }
    private static final float[] GOLD = {1f, 0.78f, 0.22f};

    /** Puts points into the buffer. */
    private static final class Pen {
        private final Matrix4f at; private final Matrix3f turn; private final int light, overlay;
        private final Vector3f tmp = new Vector3f(), way = new Vector3f();
        private VertexConsumer to; private float r, g, b;
        Pen(Matrix4f at, Matrix3f turn, int light, int overlay) { this.at = at; this.turn = turn; this.light = light; this.overlay = overlay; }
        void to(VertexConsumer v) { to = v; }
        void colour(float[] c, float shade) { r = c[0] * shade; g = c[1] * shade; b = c[2] * shade; }
        /** The game's own way to turn every point makes new objects; so the cloth's points are turned here, once for all of its layers. */
        void place(float[][][] points, int step, boolean position) {
            for (int r = 0; r < points.length; r += step) for (int c = 0; c < points[r].length; c += step) {
                float[] p = points[r][c];
                if (position) at.transformPosition(p[0], p[1], p[2], tmp); else turn.transform(tmp.set(p[0], p[1], p[2]));
                p[0] = tmp.x; p[1] = tmp.y; p[2] = tmp.z;
            }
        }
        Vector3f turned(float x, float y, float z) { return turn.transform(new Vector3f(x, y, z)); }
        private void put(float x, float y, float z, float u, float v, float nx, float ny, float nz) { to.vertex(x, y, z, r, g, b, 1, u, v, overlay, light, nx, ny, nz); }
        private void point(float[] p, float u, float v, float[] n, int facing, float k) { to.vertex(p[0], p[1], p[2], r * k, g * k, b * k, 1, u, v, overlay, light, n[0] * facing, n[1] * facing, n[2] * facing); }
        /** One square of the cloth, seen from outside (facing 1) or from inside (-1). */
        void patch(float[][][] at, float[][][] normal, float[][] shade, int r, int c, int step, int facing, boolean flag) {
            int a = facing > 0 ? c : c + step, b = facing > 0 ? c + step : c, d = r + step;
            float ua = flag ? u(a) : plainU(a), ub = flag ? u(b) : plainU(b), vr = flag ? v(r) : plainV(r), vd = flag ? v(d) : plainV(d);
            point(at[r][a], ua, vr, normal[r][a], facing, shade[r][a]); point(at[r][b], ub, vr, normal[r][b], facing, shade[r][b]);
            point(at[d][b], ub, vd, normal[d][b], facing, shade[d][b]); point(at[d][a], ua, vd, normal[d][a], facing, shade[d][a]);
        }
        void dark(float[] p, Vector3f n) { to.vertex(p[0], p[1], p[2], 0, 0, 0, p[3], 0.5f, 0.5f, overlay, light, n.x, n.y, n.z); }
        void sides(float[] p, float[] q, float[] s, float[] t, Vector3f n) { placed(p, q, s, t, n); placed(t, s, q, p, n); }
        void placed(float[] p, float[] q, float[] s, float[] t, Vector3f n) {
            put(p[0], p[1], p[2], 2 / 64f, 2 / 64f, n.x, n.y, n.z); put(q[0], q[1], q[2], 5 / 64f, 2 / 64f, n.x, n.y, n.z);
            put(s[0], s[1], s[2], 5 / 64f, 5 / 64f, n.x, n.y, n.z); put(t[0], t[1], t[2], 2 / 64f, 5 / 64f, n.x, n.y, n.z);
        }
        private void corner(float[] p, float u, float v, Vector3f n) { at.transformPosition(p[0], p[1], p[2], tmp); put(tmp.x, tmp.y, tmp.z, u, v, n.x, n.y, n.z); }
        void quad(float[] p, float[] q, float[] s, float[] t, float nx, float ny, float nz) {
            Vector3f n = turn.transform(way.set(nx, ny, nz)).normalize();
            corner(p, 2 / 64f, 2 / 64f, n); corner(q, 5 / 64f, 2 / 64f, n); corner(s, 5 / 64f, 5 / 64f, n); corner(t, 2 / 64f, 5 / 64f, n);
        }
        /** seen from both sides */
        void both(float[] p, float[] q, float[] s, float[] t, float nx, float ny, float nz) { quad(p, q, s, t, nx, ny, nz); quad(t, s, q, p, nx, ny, nz); }
        void box(float x0, float y0, float z0, float x1, float y1, float z1) {
            float[] a = {x0, y0, z0}, b = {x1, y0, z0}, c = {x1, y1, z0}, d = {x0, y1, z0}, e = {x0, y0, z1}, f = {x1, y0, z1}, g = {x1, y1, z1}, h = {x0, y1, z1};
            both(a, b, c, d, 0, 0, -1); both(e, a, d, h, -1, 0, 0); both(b, f, g, c, 1, 0, 0); both(e, f, b, a, 0, -1, 0); both(d, c, g, h, 0, 1, 0);
        }
    }
}
