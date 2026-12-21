package io.github.drawcraft.assets;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Finds vanilla textures for the server. Singleplayer/LAN already has them; a dedicated server jar does
 * not, so it uses config/drawcraft/client.jar, downloading it from Mojang if allowed.
 */
public final class AssetLocator {
    private static final String MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";
    private static final String PROBE = "assets/minecraft/textures/block/stone.png";
    private static FileSystem jar;

    private AssetLocator() {}

    public static Path locate(boolean mayDownload, Logger log) throws IOException {
        ModContainer minecraft = FabricLoader.getInstance().getModContainer("minecraft").orElseThrow();
        Optional<Path> builtIn = minecraft.findPath(PROBE);
        if (builtIn.isPresent()) return builtIn.get().getParent().getParent().getParent();

        Path file = FabricLoader.getInstance().getConfigDir().resolve("drawcraft/client.jar");
        if (!Files.isRegularFile(file)) {
            String version = minecraft.getMetadata().getVersion().getFriendlyString();
            if (!mayDownload) throw new IOException("Put the Minecraft " + version + " client jar at " + file);
            log.info("Downloading the Minecraft {} client jar from Mojang (textures only)", version);
            download(version, file);
        }
        if (jar == null || !jar.isOpen()) jar = FileSystems.newFileSystem(file);
        Path root = jar.getPath("assets/minecraft");
        if (!Files.isDirectory(root)) throw new IOException(file + " is not a Minecraft client jar");
        return root;
    }

    private static void download(String version, Path target) throws IOException {
        Map<?, ?> manifest = (Map<?, ?>) Json.parse(text(MANIFEST));
        String url = null;
        for (Object o : (List<?>) manifest.get("versions")) {
            Map<?, ?> v = (Map<?, ?>) o;
            if (version.equals(v.get("id"))) url = (String) v.get("url");
        }
        if (url == null) throw new IOException("Mojang lists no version " + version + "; copy client.jar to " + target);
        Map<?, ?> client = (Map<?, ?>) ((Map<?, ?>) ((Map<?, ?>) Json.parse(text(url))).get("downloads")).get("client");
        Files.createDirectories(target.getParent());
        Path tmp = target.resolveSibling("client.jar.part");
        try (InputStream in = open((String) client.get("url"))) {
            Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
        }
        if (!sha1(tmp).equals(client.get("sha1"))) {
            Files.delete(tmp);
            throw new IOException("Downloaded client jar failed its checksum");
        }
        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
    }

    private static InputStream open(String url) throws IOException {
        URLConnection c = URI.create(url).toURL().openConnection();
        c.setConnectTimeout(15_000);
        c.setReadTimeout(60_000);
        return c.getInputStream();
    }

    private static String text(String url) throws IOException {
        try (InputStream in = open(url)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String sha1(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-1");
            byte[] buffer = new byte[65536];
            for (int n; (n = in.read(buffer)) > 0; ) digest.update(buffer, 0, n);
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }
}
