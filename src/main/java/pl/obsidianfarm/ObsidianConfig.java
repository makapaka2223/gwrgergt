package pl.obsidianfarm;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

public class ObsidianConfig {
    public static boolean depositEnabled = true; // czy odkladac do skrzynki
    public static int thresholdStacks = 2;       // ile stackow obsydianu zanim odlozy (1-36)
    public static int chestRadius = 8;           // promien szukania skrzynki (bloki)
    public static int homeFromLeft = 3;          // ktory home od lewej w menu /home (1-9)
    public static int homeSlot = -1;             // -1 = auto, 0-53 = konkretny slot menu /home

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("obsidianfarm.properties");
    }

    public static void load() {
        try (InputStream in = Files.newInputStream(file())) {
            Properties p = new Properties();
            p.load(in);
            depositEnabled = Boolean.parseBoolean(p.getProperty("depositEnabled", "true"));
            thresholdStacks = clamp(Integer.parseInt(p.getProperty("thresholdStacks", "2")), 1, 36);
            chestRadius = clamp(Integer.parseInt(p.getProperty("chestRadius", "8")), 2, 24);
            homeFromLeft = clamp(Integer.parseInt(p.getProperty("homeFromLeft", "3")), 1, 9);
            homeSlot = clamp(Integer.parseInt(p.getProperty("homeSlot", "-1")), -1, 53);
        } catch (IOException | NumberFormatException ignored) {
            // brak pliku / blad -> zostaja domyslne
        }
    }

    public static void save() {
        Properties p = new Properties();
        p.setProperty("depositEnabled", Boolean.toString(depositEnabled));
        p.setProperty("thresholdStacks", Integer.toString(thresholdStacks));
        p.setProperty("chestRadius", Integer.toString(chestRadius));
        p.setProperty("homeFromLeft", Integer.toString(homeFromLeft));
        p.setProperty("homeSlot", Integer.toString(homeSlot));
        try (OutputStream out = Files.newOutputStream(file())) {
            p.store(out, "Obsidian Portal Farm");
        } catch (IOException ignored) {
        }
    }

    public static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }
}
