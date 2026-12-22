package io.github.drawcraft.core;

import io.github.drawcraft.assets.Assets;
import io.github.drawcraft.config.Settings;
import io.github.drawcraft.network.Wire;
import io.github.drawcraft.storage.Progress;
import io.github.drawcraft.validation.Validator;

import java.io.DataInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** The server-authoritative rules. Has no Minecraft dependencies; only the server thread calls it. */
public final class Game {
    public interface Host {
        void send(UUID player, byte[] message);
        Set<UUID> online();
        void tell(UUID player, String text);
        long now();
    }

    private static final int GALLERY_LIMIT = 8;

    private final Settings settings;
    private final Assets assets;
    private final Progress progress;
    private final Host host;

    public Game(Settings settings, Assets assets, Progress progress, Host host) {
        this.settings = settings;
        this.assets = assets;
        this.progress = progress;
        this.host = host;
    }

    public void join(UUID id, String name) {
        Progress.Player p = progress.player(id);
        p.name = name;
        // Overlays are no longer drawn; forget any that an older version locked.
        p.locked.removeIf(t -> t.endsWith("_overlay"));
        progress.partyLocked.removeIf(t -> t.endsWith("_overlay"));
        if (settings.mode == Settings.Mode.PARTY) {
            for (String t : progress.partyLocked) {
                if (!p.done.containsKey(t)) p.locked.add(t);
            }
        }
        // Drop anything somebody else has drawn, or is drawing right now.
        p.locked.removeIf(t -> takenByOther(id, t));
        progress.markDirty();
        host.send(id, Wire.message(Wire.RESET, out -> {}));
        for (String t : allDrawn()) host.send(id, artMessage(t));
        for (String t : p.locked) host.send(id, lockMessage(t));
    }

    public void blockBroken(UUID player, String block) {
        if (!settings.ignoredBlocks.contains(block)) encounter(player, assets.blockTextures(block), block);
    }

    public void mobKilled(UUID player, String mob) {
        if (settings.mobChallenges && settings.mobs.contains(mob)) encounter(player, assets.mobTextures(mob), mob);
    }

    private void encounter(UUID finder, List<String> textures, String subject) {
        List<UUID> targets = new ArrayList<>();
        targets.add(finder);
        if (settings.mode == Settings.Mode.PARTY) {
            for (UUID id : host.online()) if (!id.equals(finder)) targets.add(id);
            progress.partyLocked.addAll(textures);
        }
        for (UUID id : targets) {
            Progress.Player p = progress.player(id);
            boolean any = false;
            for (String t : textures) {
                if (p.done.containsKey(t) || takenByOther(id, t) || !p.locked.add(t)) continue;
                any = true;
                progress.markDirty();
                if (host.online().contains(id)) host.send(id, lockMessage(t));
            }
            if (any) host.tell(id, "Texture locked: " + subject.replace('_', ' ') + "! Press your DrawCraft key (J) to draw it.");
        }
    }

    /** Turns mob challenges on or off. Turning them off frees every mob texture that was still locked. */
    public void setMobChallenges(boolean on) {
        settings.mobChallenges = on;
        if (on) return;
        progress.partyLocked.removeIf(t -> t.startsWith("entity/"));
        for (Progress.Player p : progress.players.values()) {
            p.locked.removeIf(t -> t.startsWith("entity/"));
            p.openedAt.keySet().removeIf(t -> t.startsWith("entity/"));
        }
        progress.markDirty();
        for (UUID id : host.online()) join(id, progress.player(id).name);
    }

    private boolean exclusive() {
        return settings.oneDrawerPerTexture && settings.mode != Settings.Mode.PARTY;
    }

    /** A finished drawing always counts; an unfinished one only while its owner is online. */
    private boolean takenByOther(UUID player, String texture) {
        if (!exclusive()) return false;
        Set<UUID> online = host.online();
        return progress.players.entrySet().stream().anyMatch(e -> !e.getKey().equals(player)
                && (e.getValue().done.containsKey(texture)
                || online.contains(e.getKey()) && e.getValue().locked.contains(texture)));
    }

    public boolean isPlacementLocked(UUID player, String block) {
        if (!settings.lockPlacement) return false;
        Progress.Player p = progress.players.get(player);
        if (p == null) return false;
        for (String t : assets.blockTextures(block)) {
            if (p.locked.contains(t)) return true;
        }
        return false;
    }

    /** Handles one client message. Bad input is ignored. */
    public void receive(UUID player, byte[] message) {
        try {
            DataInputStream in = Wire.reader(message);
            switch (in.readByte()) {
                case Wire.OPEN -> open(player, in.readUTF());
                case Wire.SUBMIT -> submit(player, in.readUTF(), Wire.readTex(in));
                case Wire.GALLERY -> gallery(player, in.readUTF());
                case Wire.LEADERBOARD -> leaderboard(player);
                default -> { }
            }
        } catch (IOException | RuntimeException ignored) {
            // malformed packet
        }
    }

    /** The texture at the size the player draws it. */
    private Tex canvasReference(String textureId) {
        Tex t = assets.texture(textureId);
        if (t == null) return null;
        if (textureId.startsWith("entity/")) return t.fitWithin(settings.mobCanvasMax);
        // Show the colours as they look in the world, not the grey that is stored in the file.
        Tints.Tint tint = Tints.of(textureId);
        if (tint != null) return Tints.apply(t, tint.colour());
        if (textureId.equals("block/grass_block_side")) {
            Tex fringe = assets.texture(textureId + "_overlay");
            if (fringe != null) return Tints.over(t, Tints.apply(fringe, Tints.GRASS));
        }
        return t;
    }

    private void open(UUID id, String texture) {
        Progress.Player p = progress.player(id);
        Tex ref = canvasReference(texture);
        if (ref == null || !p.locked.contains(texture)) return;
        if (p.openedAt.putIfAbsent(texture, host.now()) == null) progress.markDirty();
        host.send(id, Wire.message(Wire.CHALLENGE, out -> {
            out.writeUTF(texture);
            Wire.writeTex(out, ref);
            out.writeBoolean(settings.strict);
            out.writeDouble(settings.any ? 0 : settings.threshold);
            out.writeBoolean(settings.undo);
            out.writeBoolean(settings.hints);
        }));
    }

    private void submit(UUID id, String texture, Tex drawing) {
        Progress.Player p = progress.player(id);
        Tex ref = canvasReference(texture);
        if (ref == null || !p.locked.contains(texture) || !p.openedAt.containsKey(texture)
                || drawing.width() != ref.width() || drawing.height() != ref.height()) return;
        Validator.Result r = settings.any
                ? Validator.anything(ref, drawing, settings.tolerance)
                : Validator.compare(ref, drawing, settings.tolerance, settings.threshold, settings.strict);
        host.send(id, Wire.message(Wire.RESULT, out -> {
            out.writeUTF(texture);
            out.writeDouble(r.accuracy());
            out.writeBoolean(r.passed());
            out.writeInt(settings.hints && !r.passed() ? r.wrong().length : 0);
            if (settings.hints && !r.passed()) for (boolean w : r.wrong()) out.writeBoolean(w);
        }));
        if (!r.passed()) return;

        Progress.Art before = champion(texture);
        long now = host.now();
        p.done.put(texture, new Progress.Art(drawing, r.accuracy(), now - p.openedAt.remove(texture), now));
        p.locked.remove(texture);
        progress.markDirty();
        host.send(id, Wire.message(Wire.UNLOCK, out -> out.writeUTF(texture)));
        if (champion(texture) != before) {
            byte[] art = artMessage(texture);
            for (UUID other : host.online()) host.send(other, art);
        }
        if (exclusive()) {
            progress.players.forEach((other, q) -> {
                if (q.locked.remove(texture) && host.online().contains(other)) {
                    host.send(other, Wire.message(Wire.UNLOCK, out -> out.writeUTF(texture)));
                }
            });
        }
        String line = p.name + " drew " + pretty(texture) + " (" + Math.round(r.accuracy()) + "%)";
        for (UUID other : host.online()) host.tell(other, line);
    }

    /** The drawing everyone sees, or null. */
    public Progress.Art champion(String texture) {
        Comparator<Progress.Art> order = settings.display == Settings.Display.LATEST
                ? Comparator.comparingLong(Progress.Art::submittedAt)
                : Comparator.comparingDouble(Progress.Art::accuracy)
                        .thenComparing(Progress.Art::millis, Comparator.reverseOrder());
        Progress.Art best = null;
        for (Progress.Player p : progress.players.values()) {
            Progress.Art a = p.done.get(texture);
            if (a != null && (best == null || order.compare(a, best) > 0)) best = a;
        }
        return best;
    }

    private Set<String> allDrawn() {
        Set<String> all = new LinkedHashSet<>();
        for (Progress.Player p : progress.players.values()) p.done.keySet().stream().filter(t -> !t.endsWith("_overlay")).forEach(all::add);
        return all;
    }

    private byte[] lockMessage(String texture) {
        return Wire.message(Wire.LOCK, out -> out.writeUTF(texture));
    }

    private byte[] artMessage(String texture) {
        Progress.Art a = champion(texture);
        return Wire.message(Wire.ART, out -> {
            out.writeUTF(texture);
            Wire.writeTex(out, a.tex());
        });
    }

    private record Entry(String name, Progress.Art art) {}

    private void gallery(UUID id, String texture) {
        // A player still locked on a texture must not see other drawings of it.
        if (progress.player(id).locked.contains(texture)) return;
        List<Entry> entries = new ArrayList<>();
        for (Progress.Player p : progress.players.values()) {
            Progress.Art a = p.done.get(texture);
            if (a != null) entries.add(new Entry(p.name, a));
        }
        entries.sort(Comparator.comparingDouble((Entry e) -> e.art().accuracy()).reversed()
                .thenComparingLong(e -> e.art().millis()));
        List<Entry> top = entries.subList(0, Math.min(GALLERY_LIMIT, entries.size()));
        host.send(id, Wire.message(Wire.GALLERY_LIST, out -> {
            out.writeUTF(texture);
            out.writeInt(top.size());
            for (Entry e : top) {
                out.writeUTF(e.name());
                out.writeDouble(e.art().accuracy());
                out.writeLong(e.art().millis());
                Wire.writeTex(out, e.art().tex());
            }
        }));
    }

    public record Row(String name, int count, double accuracy, long millis) {}

    public List<Row> rows() {
        Map<UUID, Row> rows = new LinkedHashMap<>();
        progress.players.forEach((id, p) -> {
            if (p.done.isEmpty()) return;
            double acc = p.done.values().stream().mapToDouble(Progress.Art::accuracy).average().orElse(0);
            long time = (long) p.done.values().stream().mapToLong(Progress.Art::millis).average().orElse(0);
            rows.put(id, new Row(p.name, p.done.size(), acc, time));
        });
        return rows.values().stream()
                .sorted(Comparator.comparingInt(Row::count).reversed()
                        .thenComparing(Comparator.comparingDouble(Row::accuracy).reversed())
                        .thenComparingLong(Row::millis))
                .toList();
    }

    private void leaderboard(UUID id) {
        List<Row> rows = rows();
        List<Row> top = rows.subList(0, Math.min(20, rows.size()));
        host.send(id, Wire.message(Wire.BOARD, out -> {
            out.writeInt(top.size());
            for (Row r : top) {
                out.writeUTF(r.name());
                out.writeInt(r.count());
                out.writeDouble(r.accuracy());
                out.writeLong(r.millis());
            }
        }));
    }

    public static String pretty(String textureId) {
        return textureId.substring(textureId.lastIndexOf('/') + 1).replace('_', ' ');
    }
}
