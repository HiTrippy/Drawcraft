package io.github.drawcraft.assets;

import io.github.drawcraft.core.Tex;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * Minimal PNG reader that returns stored sample values exactly. ImageIO applies gamma conversion to
 * greyscale PNGs, which would make the server disagree with what the game draws.
 * Interlaced images are not supported (vanilla textures are not interlaced).
 */
public final class PngDecoder {
    private PngDecoder() {}

    public static Tex decode(InputStream raw) throws IOException {
        DataInputStream in = new DataInputStream(raw);
        if (in.readLong() != 0x89504E470D0A1A0AL) throw new IOException("not a PNG");
        int w = 0, h = 0, depth = 0, type = 0;
        int[] palette = null;
        byte[] trns = null;
        ByteArrayOutputStream idat = new ByteArrayOutputStream();
        while (true) {
            int len = in.readInt();
            int chunk = in.readInt();
            if (len < 0 || len > 4_000_000) throw new IOException("bad chunk");
            byte[] data = in.readNBytes(len);
            in.readInt(); // CRC
            if (chunk == 0x49484452) { // IHDR
                w = intAt(data, 0);
                h = intAt(data, 4);
                depth = data[8];
                type = data[9];
                if (data[12] != 0) throw new IOException("interlaced PNG not supported");
                if (w < 1 || h < 1 || w > Tex.MAX_SIDE || h > Tex.MAX_SIDE) throw new IOException("size " + w + "x" + h);
            } else if (chunk == 0x504C5445) { // PLTE
                palette = new int[len / 3];
                for (int i = 0; i < palette.length; i++) {
                    palette[i] = 0xFF000000 | (data[3 * i] & 255) << 16 | (data[3 * i + 1] & 255) << 8 | (data[3 * i + 2] & 255);
                }
            } else if (chunk == 0x74524E53) { // tRNS
                trns = data;
            } else if (chunk == 0x49444154) { // IDAT
                idat.write(data);
            } else if (chunk == 0x49454E44) { // IEND
                break;
            }
        }
        int channels = switch (type) {
            case 0, 3 -> 1;
            case 2 -> 3;
            case 4 -> 2;
            case 6 -> 4;
            default -> throw new IOException("colour type " + type);
        };
        int stride = (w * channels * depth + 7) / 8;
        int bpp = Math.max(1, channels * depth / 8);
        byte[] scan = inflate(idat.toByteArray(), (stride + 1) * h);
        byte[] prev = new byte[stride], cur = new byte[stride];
        int[] out = new int[w * h];
        for (int y = 0; y < h; y++) {
            int filter = scan[y * (stride + 1)];
            System.arraycopy(scan, y * (stride + 1) + 1, cur, 0, stride);
            for (int i = 0; i < stride; i++) {
                int a = i >= bpp ? cur[i - bpp] & 255 : 0;
                int b = prev[i] & 255;
                int c = i >= bpp ? prev[i - bpp] & 255 : 0;
                int add = switch (filter) {
                    case 0 -> 0;
                    case 1 -> a;
                    case 2 -> b;
                    case 3 -> (a + b) / 2;
                    case 4 -> paeth(a, b, c);
                    default -> throw new IOException("filter " + filter);
                };
                cur[i] = (byte) (cur[i] + add);
            }
            for (int x = 0; x < w; x++) {
                int[] s = new int[channels];
                for (int k = 0; k < channels; k++) s[k] = sample(cur, x * channels + k, depth);
                out[y * w + x] = toArgb(type, depth, s, palette, trns);
            }
            byte[] t = prev;
            prev = cur;
            cur = t;
        }
        return new Tex(w, h, out);
    }

    private static int toArgb(int type, int depth, int[] s, int[] palette, byte[] trns) throws IOException {
        int max = (1 << depth) - 1;
        switch (type) {
            case 3 -> {
                if (palette == null || s[0] >= palette.length) throw new IOException("bad palette index");
                int alpha = trns != null && s[0] < trns.length ? trns[s[0]] & 255 : 255;
                return palette[s[0]] & 0xFFFFFF | alpha << 24;
            }
            case 0, 4 -> {
                int g = s[0] * 255 / max;
                int a = type == 4 ? s[1] * 255 / max : 255;
                if (type == 0 && trns != null && s[0] == ((trns[0] & 255) << 8 | (trns[1] & 255))) a = 0;
                return a << 24 | g << 16 | g << 8 | g;
            }
            default -> {
                int r = s[0] * 255 / max, g = s[1] * 255 / max, b = s[2] * 255 / max;
                int a = type == 6 ? s[3] * 255 / max : 255;
                if (type == 2 && trns != null && s[0] == ((trns[0] & 255) << 8 | (trns[1] & 255))
                        && s[1] == ((trns[2] & 255) << 8 | (trns[3] & 255))
                        && s[2] == ((trns[4] & 255) << 8 | (trns[5] & 255))) a = 0;
                return a << 24 | r << 16 | g << 8 | b;
            }
        }
    }

    private static int sample(byte[] row, int index, int depth) {
        if (depth == 8) return row[index] & 255;
        if (depth == 16) return (row[index * 2] & 255) << 8 | (row[index * 2 + 1] & 255);
        int bit = index * depth;
        return (row[bit / 8] >> (8 - depth - bit % 8)) & ((1 << depth) - 1);
    }

    private static int paeth(int a, int b, int c) {
        int p = a + b - c, pa = Math.abs(p - a), pb = Math.abs(p - b), pc = Math.abs(p - c);
        return pa <= pb && pa <= pc ? a : pb <= pc ? b : c;
    }

    private static byte[] inflate(byte[] data, int expected) throws IOException {
        Inflater inflater = new Inflater();
        try {
            inflater.setInput(data);
            byte[] out = new byte[expected];
            int n = 0;
            while (n < expected) {
                int got = inflater.inflate(out, n, expected - n);
                if (got == 0) throw new IOException("truncated PNG");
                n += got;
            }
            return out;
        } catch (DataFormatException e) {
            throw new IOException(e);
        } finally {
            inflater.end();
        }
    }

    private static int intAt(byte[] d, int o) {
        return (d[o] & 255) << 24 | (d[o + 1] & 255) << 16 | (d[o + 2] & 255) << 8 | (d[o + 3] & 255);
    }
}
