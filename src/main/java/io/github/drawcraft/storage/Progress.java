package io.github.drawcraft.storage;

import io.github.drawcraft.core.Tex;
import io.github.drawcraft.network.Wire;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Everything saved per world. */
public final class Progress {
    public record Art(Tex tex, double accuracy, long millis, long submittedAt) {}

    public static final class Player {
        public String name = "?";
        public final Set<String> locked = new LinkedHashSet<>();
        public final Map<String, Long> openedAt = new HashMap<>();
        public final Map<String, Art> done = new LinkedHashMap<>();
    }

    public final Map<UUID, Player> players = new LinkedHashMap<>();
    /** Textures locked for everyone (party mode), so late joiners get them too. */
    public final Set<String> partyLocked = new LinkedHashSet<>();
    private boolean dirty;

    public Player player(UUID id) {
        return players.computeIfAbsent(id, k -> new Player());
    }

    public void markDirty() {
        dirty = true;
    }

    public void saveIfDirty(Path file) throws IOException {
        if (dirty) save(file);
    }

    public void save(Path file) throws IOException {
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(tmp)))) {
            out.writeInt(1); // format version
            out.writeInt(partyLocked.size());
            for (String t : partyLocked) out.writeUTF(t);
            out.writeInt(players.size());
            for (Map.Entry<UUID, Player> e : players.entrySet()) {
                Player p = e.getValue();
                out.writeLong(e.getKey().getMostSignificantBits());
                out.writeLong(e.getKey().getLeastSignificantBits());
                out.writeUTF(p.name);
                out.writeInt(p.locked.size());
                for (String t : p.locked) out.writeUTF(t);
                out.writeInt(p.openedAt.size());
                for (Map.Entry<String, Long> o : p.openedAt.entrySet()) {
                    out.writeUTF(o.getKey());
                    out.writeLong(o.getValue());
                }
                out.writeInt(p.done.size());
                for (Map.Entry<String, Art> d : p.done.entrySet()) {
                    out.writeUTF(d.getKey());
                    Wire.writeTex(out, d.getValue().tex());
                    out.writeDouble(d.getValue().accuracy());
                    out.writeLong(d.getValue().millis());
                    out.writeLong(d.getValue().submittedAt());
                }
            }
        }
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        dirty = false;
    }

    /** A missing file is a fresh world; a damaged one throws so it is not overwritten. */
    public static Progress load(Path file) throws IOException {
        Progress result = new Progress();
        if (!Files.exists(file)) return result;
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
            if (in.readInt() != 1) throw new IOException("unknown save version");
            for (int i = in.readInt(); i > 0; i--) result.partyLocked.add(in.readUTF());
            for (int i = in.readInt(); i > 0; i--) {
                Player p = result.player(new UUID(in.readLong(), in.readLong()));
                p.name = in.readUTF();
                for (int n = in.readInt(); n > 0; n--) p.locked.add(in.readUTF());
                for (int n = in.readInt(); n > 0; n--) p.openedAt.put(in.readUTF(), in.readLong());
                for (int n = in.readInt(); n > 0; n--) {
                    String texture = in.readUTF();
                    p.done.put(texture, new Art(Wire.readTex(in), in.readDouble(), in.readLong(), in.readLong()));
                }
            }
        }
        return result;
    }
}
