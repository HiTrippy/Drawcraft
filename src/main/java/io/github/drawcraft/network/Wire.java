package io.github.drawcraft.network;

import io.github.drawcraft.core.Tex;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInput;
import java.io.DataInputStream;
import java.io.DataOutput;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;

/** Byte format shared by the network protocol and the save file. */
public final class Wire {
    private Wire() {}

    // client -> server
    public static final byte OPEN = 1, SUBMIT = 2, GALLERY = 3, LEADERBOARD = 4, HELLO = 5, BUSY = 6;
    // server -> client
    public static final byte RESET = 10, LOCK = 11, UNLOCK = 12, ART = 13, CHALLENGE = 14, RESULT = 15, GALLERY_LIST = 16, BOARD = 17;

    public interface Writer {
        void write(DataOutputStream out) throws IOException;
    }

    public static byte[] message(byte type, Writer body) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeByte(type);
            body.write(out);
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static DataInputStream reader(byte[] message) {
        return new DataInputStream(new ByteArrayInputStream(message));
    }

    public static void writeTex(DataOutput out, Tex t) throws IOException {
        out.writeShort(t.width());
        out.writeShort(t.height());
        for (int p : t.argb()) out.writeInt(p);
    }

    public static Tex readTex(DataInput in) throws IOException {
        int w = in.readShort(), h = in.readShort();
        if (w < 1 || h < 1 || w > Tex.MAX_SIDE || h > Tex.MAX_SIDE) throw new IOException("bad size");
        int[] px = new int[w * h];
        for (int i = 0; i < px.length; i++) px[i] = in.readInt();
        return new Tex(w, h, px);
    }
}
