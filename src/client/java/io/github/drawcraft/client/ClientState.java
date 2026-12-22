package io.github.drawcraft.client;

import io.github.drawcraft.core.Tex;
import io.github.drawcraft.network.Payloads;
import io.github.drawcraft.network.Wire;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import java.io.DataInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** What the server has told this client, plus unfinished drawings. */
public final class ClientState {
    public record Challenge(String texture, Tex reference, boolean strict, double threshold,
                            boolean undo, boolean hints, boolean eyedropReference) {}
    public record Result(String texture, double accuracy, boolean passed, boolean[] wrong) {}
    public record GalleryEntry(String name, double accuracy, long millis, Tex tex) {}
    public record BoardRow(String name, int count, double accuracy, long millis) {}

    public static final Set<String> locked = new LinkedHashSet<>();
    public static final Map<String, Tex> art = new HashMap<>();
    /** Textures whose on-screen look must be refreshed. */
    public static final Set<String> dirty = new HashSet<>();
    public static final Map<String, Challenge> challenges = new HashMap<>();
    public static final Map<String, int[]> drafts = new HashMap<>();
    public static final List<String> completed = new ArrayList<>();
    public static Result lastResult;
    public static String galleryTexture;
    public static List<GalleryEntry> gallery = List.of();
    public static List<BoardRow> board = List.of();
    public static boolean newChallenge;

    private ClientState() {}

    public static void send(byte type, Wire.Writer body) {
        if (ClientPlayNetworking.canSend(Payloads.ToServer.TYPE)) {
            ClientPlayNetworking.send(new Payloads.ToServer(Wire.message(type, body)));
        }
    }

    public static void reset() {
        dirty.addAll(locked);
        dirty.addAll(art.keySet());
        locked.clear();
        art.clear();
        challenges.clear();
        drafts.clear();
        completed.clear();
        lastResult = null;
        galleryTexture = null;
        gallery = List.of();
        board = List.of();
        newChallenge = false;
    }

    public static void receive(byte[] message) {
        try {
            DataInputStream in = Wire.reader(message);
            byte type = in.readByte();
            org.slf4j.LoggerFactory.getLogger("drawcraft").info("DrawCraft client got message type {}", type);
            switch (type) {
                case Wire.RESET -> reset();
                case Wire.LOCK -> {
                    String t = in.readUTF();
                    locked.add(t);
                    dirty.add(t);
                    newChallenge = true;
                }
                case Wire.UNLOCK -> {
                    String t = in.readUTF();
                    locked.remove(t);
                    challenges.remove(t);
                    drafts.remove(t);
                    dirty.add(t);
                    if (!completed.contains(t)) completed.add(t);
                }
                case Wire.ART -> {
                    String t = in.readUTF();
                    art.put(t, Wire.readTex(in));
                    dirty.add(t);
                    if (!completed.contains(t)) completed.add(t);
                }
                case Wire.CHALLENGE -> {
                    Challenge c = new Challenge(in.readUTF(), Wire.readTex(in), in.readBoolean(), in.readDouble(),
                            in.readBoolean(), in.readBoolean(), in.readBoolean());
                    challenges.put(c.texture(), c);
                }
                case Wire.RESULT -> {
                    String t = in.readUTF();
                    double accuracy = in.readDouble();
                    boolean passed = in.readBoolean();
                    int n = in.readInt();
                    boolean[] wrong = new boolean[Math.clamp(n, 0, 128 * 128)];
                    for (int i = 0; i < wrong.length; i++) wrong[i] = in.readBoolean();
                    lastResult = new Result(t, accuracy, passed, wrong);
                }
                case Wire.GALLERY_LIST -> {
                    galleryTexture = in.readUTF();
                    List<GalleryEntry> list = new ArrayList<>();
                    for (int i = in.readInt(); i > 0; i--) {
                        list.add(new GalleryEntry(in.readUTF(), in.readDouble(), in.readLong(), Wire.readTex(in)));
                    }
                    gallery = list;
                }
                case Wire.BOARD -> {
                    List<BoardRow> list = new ArrayList<>();
                    for (int i = in.readInt(); i > 0; i--) {
                        list.add(new BoardRow(in.readUTF(), in.readInt(), in.readDouble(), in.readLong()));
                    }
                    board = list;
                }
                default -> { }
            }
        } catch (IOException e) {
            throw new IllegalStateException("Bad DrawCraft packet", e);
        }
    }
}
