package io.github.drawcraft.client.gui;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** The colours used most recently, newest first, remembered between sessions. */
final class RecentColours {
    static final int LIMIT = 16;
    private static List<Integer> colours;

    private RecentColours() {}

    static List<Integer> list() {
        if (colours == null) {
            colours = new ArrayList<>();
            try {
                if (Files.exists(file())) {
                    for (String hex : Files.readString(file()).trim().split(",")) {
                        if (!hex.isEmpty() && colours.size() < LIMIT) colours.add(0xFF000000 | Integer.parseInt(hex, 16));
                    }
                }
            } catch (IOException | NumberFormatException ignored) {
                // start with an empty list
            }
        }
        return colours;
    }

    static void add(int argb) {
        List<Integer> list = list();
        if (!list.isEmpty() && list.get(0) == argb) return;
        list.remove(Integer.valueOf(argb));
        list.add(0, argb);
        while (list.size() > LIMIT) list.remove(list.size() - 1);
        try {
            Files.writeString(file(), String.join(",", list.stream().map(c -> String.format("%06x", c & 0xFFFFFF)).toList()));
        } catch (IOException ignored) {
            // still remembered until the game closes
        }
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("drawcraft-colours.txt");
    }
}
