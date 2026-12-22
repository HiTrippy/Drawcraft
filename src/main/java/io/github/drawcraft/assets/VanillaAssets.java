package io.github.drawcraft.assets;

import io.github.drawcraft.core.Tex;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/** Reads blockstates, models and textures from an "assets/minecraft" directory (usually inside a jar). */
public final class VanillaAssets implements Assets {
    private final Path root;
    private final Map<String, Optional<Tex>> textures = new HashMap<>();
    private final Map<String, List<String>> blocks = new HashMap<>();
    private final Map<String, List<String>> mobs = new HashMap<>();

    public VanillaAssets(Path root) {
        this.root = root;
    }

    @Override
    public Tex texture(String id) {
        return textures.computeIfAbsent(id, key -> {
            Path file = root.resolve("textures/" + key + ".png");
            if (!Files.isRegularFile(file)) return Optional.empty();
            try (InputStream in = Files.newInputStream(file)) {
                Tex t = PngDecoder.decode(in);
                // Animated block textures are vertical strips; leave those alone.
                if (key.startsWith("block/") && t.width() != t.height()) return Optional.empty();
                for (int p : t.argb()) {
                    if ((p >>> 24) != 0) return Optional.of(t);
                }
                return Optional.empty();
            } catch (IOException | RuntimeException e) {
                return Optional.empty();
            }
        }).orElse(null);
    }

    @Override
    public List<String> blockTextures(String name) {
        return blocks.computeIfAbsent(name, this::resolveBlock);
    }

    private List<String> resolveBlock(String name) {
        Map<?, ?> state = readJson("blockstates/" + name + ".json");
        if (state == null) return List.of();
        Set<String> models = new LinkedHashSet<>();
        if (state.get("variants") instanceof Map<?, ?> variants) {
            // Prefer the unlit / default-looking variant for blocks like furnaces.
            Object chosen = null;
            for (Map.Entry<?, ?> e : variants.entrySet()) {
                if (chosen == null) chosen = e.getValue();
                if (!String.valueOf(e.getKey()).contains("lit=true")) { chosen = e.getValue(); break; }
            }
            addModel(models, chosen);
        } else if (state.get("multipart") instanceof List<?> parts) {
            for (Object part : parts) {
                if (part instanceof Map<?, ?> m) addModel(models, m.get("apply"));
            }
        }
        Set<String> out = new LinkedHashSet<>();
        for (String model : models) collect(model, out);
        // Overlays (the grass fringe) are not drawn separately; the client hides them instead.
        out.removeIf(id -> id.endsWith("_overlay") || texture(id) == null);
        return List.copyOf(out);
    }

    private static void addModel(Set<String> out, Object variant) {
        if (variant instanceof List<?> list && !list.isEmpty()) variant = list.get(0);
        if (variant instanceof Map<?, ?> m && m.get("model") instanceof String s) out.add(strip(s));
    }

    /** Walks the parent chain, then resolves "#name" references of every texture slot. */
    private void collect(String model, Set<String> out) {
        Map<String, String> slots = new LinkedHashMap<>();
        for (int depth = 0; model != null && depth < 16; depth++) {
            Map<?, ?> json = readJson("models/" + model + ".json");
            if (json == null) break;
            if (json.get("textures") instanceof Map<?, ?> t) {
                for (Map.Entry<?, ?> e : t.entrySet()) {
                    Object v = e.getValue();
                    if (v instanceof Map<?, ?> m) v = m.get("sprite");
                    if (v instanceof String s) slots.putIfAbsent(String.valueOf(e.getKey()), s);
                }
            }
            model = json.get("parent") instanceof String p ? strip(p) : null;
        }
        boolean onlyParticle = slots.keySet().equals(Set.of("particle"));
        for (Map.Entry<String, String> e : slots.entrySet()) {
            if (e.getKey().equals("particle") && !onlyParticle) continue;
            String v = e.getValue();
            for (int depth = 0; v != null && v.startsWith("#") && depth < 16; depth++) v = slots.get(v.substring(1));
            if (v != null && !v.startsWith("#") && strip(v).startsWith("block/")) out.add(strip(v));
        }
    }

    @Override
    public List<String> mobTextures(String name) {
        return mobs.computeIfAbsent(name, this::resolveMob);
    }

    private List<String> resolveMob(String name) {
        List<String> files = new ArrayList<>();
        Path dir = root.resolve("textures/entity/" + name);
        if (Files.isDirectory(dir)) {
            try (Stream<Path> s = Files.list(dir)) {
                s.map(p -> p.getFileName().toString()).filter(f -> f.endsWith(".png"))
                        .map(f -> f.substring(0, f.length() - 4)).sorted().forEach(files::add);
            } catch (IOException ignored) {
                // treated as no textures
            }
        }
        List<String> out = new ArrayList<>();
        String main = pick(files, name, name + "_temperate", "temperate_" + name);
        if (main != null) out.add("entity/" + name + "/" + main);
        else if (Files.isRegularFile(root.resolve("textures/entity/" + name + ".png"))) out.add("entity/" + name);
        if (name.equals("sheep")) {
            String wool = pick(files, "sheep_wool", "wool", "sheep_fur");
            if (wool != null) out.add("entity/sheep/" + wool);
        }
        out.removeIf(id -> texture(id) == null);
        return List.copyOf(out);
    }

    private static String pick(List<String> files, String... wanted) {
        for (String w : wanted) if (files.contains(w)) return w;
        return null;
    }

    private Map<?, ?> readJson(String path) {
        Path file = root.resolve(path);
        if (!Files.isRegularFile(file)) return null;
        try {
            return Json.parse(Files.readString(file, StandardCharsets.UTF_8)) instanceof Map<?, ?> m ? m : null;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static String strip(String id) {
        return id.startsWith("minecraft:") ? id.substring(10) : id;
    }
}
