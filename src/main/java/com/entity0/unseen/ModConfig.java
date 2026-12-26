package com.entity0.unseen;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.minecraftforge.fml.loading.FMLPaths;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * JSON config at config/entity0_unseen/config.json.
 * Created automatically on the first start with default values.
 */
public class ModConfig {
    private static final Logger LOG = LoggerFactory.getLogger("Entity0Unseen");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** Master switch for the whole director. */
    public boolean enabled = true;
    /** Allow physical scenes and quiet hints. */
    public boolean scenesEnabled = true;
    /** Tension recalculation interval in seconds (300 ticks = 15 s). */
    public int tensionIntervalSeconds = 15;
    /** Tension below this value hides the fear bar. */
    public int uneaseThreshold = 20;
    /** Quiet hints start at this tension (45..). */
    public int hintThreshold = 45;
    /** Physical scenes start at this tension (70..). */
    public int sceneThreshold = 70;
    /** Peak scenes start at this tension (85..). */
    public int peakThreshold = 85;
    /** Chance to run a quiet hint when 45 <= tension < 70. */
    public double hintChance = 0.35;
    /** Minimum time between scenes for one player, seconds. */
    public int sceneCooldownSeconds = 180;
    /** Release time after a heavy/peak scene, minimum seconds. */
    public int releaseMinSeconds = 300;
    /** Release time after a heavy/peak scene, maximum seconds. */
    public int releaseMaxSeconds = 480;
    /** Recent death/chat/voice counts as an alert for this many seconds. */
    public int alertWindowSeconds = 45;
    /** A player farther than this distance from every other player is "alone". */
    public double aloneDistance = 35.0;
    /** Save 16 kHz mono WAV voice fragments into voice_queue (needs voicechat). */
    public boolean saveVoiceFragments = true;
    /** Optional external bridge URL. Empty by default: the mod needs no bridge. */
    public String bridgeUrl = "";

    public static Path configDir() {
        return FMLPaths.CONFIGDIR.get().resolve(Entity0UnseenMod.MOD_ID);
    }

    public static Path configPath() {
        return configDir().resolve("config.json");
    }

    public static ModConfig load() {
        ModConfig cfg = new ModConfig();
        try {
            Files.createDirectories(configDir());
            Path path = configPath();
            if (Files.isRegularFile(path)) {
                String text = Files.readString(path, StandardCharsets.UTF_8);
                ModConfig parsed = GSON.fromJson(text, ModConfig.class);
                if (parsed != null) {
                    cfg = parsed;
                }
                cfg.sanitize();
                Files.writeString(path, GSON.toJson(cfg), StandardCharsets.UTF_8);
                LOG.info("ENTITY_0: Unseen: loaded {}", path);
            } else {
                Files.writeString(path, GSON.toJson(cfg), StandardCharsets.UTF_8);
                LOG.info("ENTITY_0: Unseen: created default config {}", path);
            }
        } catch (Throwable t) {
            LOG.warn("ENTITY_0: Unseen: cannot read or write config, using defaults", t);
        }
        return cfg;
    }

    private void sanitize() {
        tensionIntervalSeconds = clamp(tensionIntervalSeconds, 5, 300);
        hintThreshold = clamp(hintThreshold, 1, 100);
        sceneThreshold = clamp(sceneThreshold, 1, 100);
        peakThreshold = clamp(peakThreshold, 1, 100);
        if (uneaseThreshold < 0) uneaseThreshold = 0;
        if (uneaseThreshold > hintThreshold) uneaseThreshold = hintThreshold;
        if (sceneThreshold < hintThreshold) sceneThreshold = hintThreshold;
        if (peakThreshold < sceneThreshold) peakThreshold = sceneThreshold;
        hintChance = Math.max(0.0, Math.min(1.0, hintChance));
        sceneCooldownSeconds = clamp(sceneCooldownSeconds, 0, 3600);
        releaseMinSeconds = clamp(releaseMinSeconds, 0, 3600);
        releaseMaxSeconds = clamp(releaseMaxSeconds, 0, 3600);
        if (releaseMaxSeconds < releaseMinSeconds) releaseMaxSeconds = releaseMinSeconds;
        alertWindowSeconds = clamp(alertWindowSeconds, 0, 600);
        if (aloneDistance < 1.0) aloneDistance = 1.0;
        if (bridgeUrl == null) bridgeUrl = "";
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
