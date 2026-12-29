package io.github.dryjorse.minecommunism;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import io.github.dryjorse.minecommunism.server.Host;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Between the window and the server. A request and its answer are JSON, packed and cut into pieces the game lets through;
 * besides, the server tells those with the window open that something has changed. Either side may lack the mod.
 */
public final class Net {
    private Net() {}

    /** what the two sides understand; the pieces themselves never change */
    private static final int PROTOCOL = 2;
    private static final String VERSION = "1";
    private static final int PIECE = 30_000, SMALL = 64 * 1024, BIG = 1024 * 1024, UNPACKED = 8;
    private static final int PER_SECOND = 100;
    private static final Gson GSON = new Gson();

    static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(new ResourceLocation(MineCommunism.ID, "main"), () -> VERSION,
            v -> true, v -> true); // a mismatch is told in the window, the player still joins

    /** One piece of a message; pieces of one message come in a row. */
    private record Piece(boolean last, byte[] data) {
        static Piece read(FriendlyByteBuf b) { return new Piece(b.readBoolean(), b.readByteArray(PIECE)); }
        void write(FriendlyByteBuf b) { b.writeBoolean(last); b.writeByteArray(data); }
    }
    private record Changed(long v) {}
    private record Capes() {}
    private record Borders() {}
    private record Watch(boolean on) {}

    /** Set by the game's client; the server never needs them. */
    static Consumer<JsonObject> onAnswer = o -> {};
    static LongConsumer onChanged = v -> {};
    static Runnable onCapes = () -> {}, onBorders = () -> {};

    /** What has come so far of a message. */
    private static final class Inbox {
        ByteArrayOutputStream got = new ByteArrayOutputStream();
        boolean skip;
        long second; int asked;
        /** the whole message, or null while it is not complete or when it is too big */
        byte[] add(Piece p, int max) {
            if (got.size() + p.data.length > max) skip = true;
            if (!skip) got.writeBytes(p.data);
            if (!p.last) return null;
            byte[] all = skip ? null : got.toByteArray();
            got = new ByteArrayOutputStream(); skip = false;
            return all;
        }
    }
    private static final Map<ServerPlayer, Inbox> FROM = new WeakHashMap<>();
    private static Inbox answer = new Inbox();

    static void init() {
        CHANNEL.registerMessage(0, Piece.class, Piece::write, Piece::read, (p, c) -> {
            NetworkEvent.Context x = c.get();
            ServerPlayer who = x.getSender();
            x.enqueueWork(() -> { if (who == null) answered(p); else asked(who, p); });
            x.setPacketHandled(true);
        });
        CHANNEL.registerMessage(1, Changed.class, (m, b) -> b.writeVarLong(m.v), b -> new Changed(b.readVarLong()), (m, c) -> {
            c.get().enqueueWork(() -> onChanged.accept(m.v));
            c.get().setPacketHandled(true);
        }, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(2, Watch.class, (m, b) -> b.writeBoolean(m.on), b -> new Watch(b.readBoolean()), (m, c) -> {
            ServerPlayer who = c.get().getSender();
            c.get().enqueueWork(() -> { if (who != null) Host.watch(who, m.on); });
            c.get().setPacketHandled(true);
        }, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(3, Capes.class, (m, b) -> {}, b -> new Capes(), (m, c) -> {
            c.get().enqueueWork(() -> onCapes.run());
            c.get().setPacketHandled(true);
        }, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(4, Borders.class, (m, b) -> {}, b -> new Borders(), (m, c) -> {
            c.get().enqueueWork(() -> onBorders.run());
            c.get().setPacketHandled(true);
        }, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
    }

    // ---------- on the server

    private static void asked(ServerPlayer who, Piece p) {
        Inbox in = FROM.computeIfAbsent(who, k -> new Inbox());
        boolean trusted = in.got.size() + p.data.length > SMALL && Host.trusted(who);
        byte[] all = in.add(p, trusted ? BIG : SMALL);
        if (all == null) return;
        long now = System.currentTimeMillis() / 1000;
        if (in.second != now) { in.second = now; in.asked = 0; }
        if (++in.asked > PER_SECOND) return;
        JsonObject o;
        String method, path;
        try {
            o = unpack(all, (trusted ? BIG : SMALL) * UNPACKED);
            method = o.get("m").getAsString(); path = o.get("p").getAsString();
        } catch (IOException | RuntimeException e) { MineCommunism.LOG.warn("A bad request from {}: {}", who.getGameProfile().getName(), e.toString()); return; }
        int v = o.has("v") ? o.get("v").getAsInt() : 0;
        Host.Answer a = v != PROTOCOL ? Host.refuse(426, v < PROTOCOL ? "Обновите мод MineCommunism: у вас старая версия." : "На сервере старая версия мода MineCommunism, админу нужно её обновить.") : Host.ask(who, method, path, o.get("b") instanceof JsonObject b ? b : new JsonObject());
        JsonObject out = new JsonObject();
        out.add("n", o.get("n")); out.addProperty("c", a.code()); out.add("b", a.body());
        send(out, piece -> CHANNEL.send(PacketDistributor.PLAYER.with(() -> who), piece));
    }
    public static void changed(ServerPlayer p, long v) { CHANNEL.send(PacketDistributor.PLAYER.with(() -> p), new Changed(v)); }

    /** Only to those who have asked for capes: an older game does not know this message. */
    public static void capes(ServerPlayer p) { CHANNEL.send(PacketDistributor.PLAYER.with(() -> p), new Capes()); }
    /** The same for those who have asked for the borders of colonies. */
    public static void borders(ServerPlayer p) { CHANNEL.send(PacketDistributor.PLAYER.with(() -> p), new Borders()); }

    // ---------- in the game

    private static void answered(Piece p) {
        byte[] all = answer.add(p, Integer.MAX_VALUE);
        if (all == null) return;
        try { onAnswer.accept(unpack(all, Integer.MAX_VALUE)); } catch (IOException | RuntimeException e) { MineCommunism.LOG.warn("A bad answer of the server", e); }
    }
    static void ask(int n, String method, String path, Object body) {
        JsonObject o = new JsonObject();
        o.addProperty("n", n); o.addProperty("v", PROTOCOL); o.addProperty("m", method); o.addProperty("p", path);
        if (body != null) o.add("b", GSON.toJsonTree(body));
        send(o, CHANNEL::sendToServer);
    }
    static void watch(boolean on) { CHANNEL.sendToServer(new Watch(on)); }
    /** After leaving a server: half an answer must not meet the next one. */
    static void forget() { answer = new Inbox(); }

    // ---------- packing

    private static void send(JsonObject o, Consumer<Piece> to) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream z = new GZIPOutputStream(out)) { z.write(GSON.toJson(o).getBytes(StandardCharsets.UTF_8)); } catch (IOException e) { throw new IllegalStateException(e); }
        byte[] all = out.toByteArray();
        for (int at = 0; at < all.length; at += PIECE) to.accept(new Piece(at + PIECE >= all.length, Arrays.copyOfRange(all, at, Math.min(all.length, at + PIECE))));
    }
    private static JsonObject unpack(byte[] all, int max) throws IOException {
        try (GZIPInputStream z = new GZIPInputStream(new ByteArrayInputStream(all))) {
            byte[] text = z.readNBytes(max);
            if (z.read() >= 0) throw new IOException("too long");
            return GSON.fromJson(new String(text, StandardCharsets.UTF_8), JsonObject.class);
        }
    }
}
