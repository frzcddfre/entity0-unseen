package com.entity0.unseen;

import com.mojang.logging.LogUtils;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Per-player tension (0..100), recalculated every 15 seconds (300 ticks).
 * Also runs the scene cooldown (180 s) and the release window (300..480 s).
 */
public class TensionDirector {
    private static final Logger LOG = LogUtils.getLogger();
    private static final int TICKS_PER_SECOND = 20;

    private final ModConfig config;
    private final FearBarManager fearBars;
    private final HorrorScenes scenes;

    private final Map<UUID, PlayerState> states = new ConcurrentHashMap<>();
    private final Map<UUID, Long> alertTimes = new ConcurrentHashMap<>();
    private int tickCounter = 0;

    private static final class PlayerState {
        int tension = 0;
        long lastSceneAt = 0L;
        long releaseUntil = 0L;
        String lastName = "";
        String lastScene = "";
    }

    public TensionDirector(ModConfig config, FearBarManager fearBars, HorrorScenes scenes) {
        this.config = config;
        this.fearBars = fearBars;
        this.scenes = scenes;
    }

    public void noteAlert(ServerPlayer player) {
        if (player != null) {
            noteAlert(player.getUUID());
        }
    }

    public void noteAlert(UUID playerId) {
        if (playerId != null) {
            alertTimes.put(playerId, System.currentTimeMillis());
        }
    }

    public void onServerTick(MinecraftServer server) {
        if (server == null) {
            return;
        }
        scenes.tick(server);
        if (!config.enabled) {
            return;
        }
        tickCounter++;
        int intervalTicks = Math.max(1, config.tensionIntervalSeconds) * TICKS_PER_SECOND;
        if (tickCounter < intervalTicks) {
            return;
        }
        tickCounter = 0;
        runCycle(server);
    }

    private void runCycle(MinecraftServer server) {
        long now = System.currentTimeMillis();
        List<ServerPlayer> players = new ArrayList<>(server.getPlayerList().getPlayers());
        Set<UUID> online = new HashSet<>();
        for (ServerPlayer p : players) {
            online.add(p.getUUID());
        }
        states.keySet().removeIf(id -> !online.contains(id));
        alertTimes.keySet().removeIf(id -> !online.contains(id));

        for (ServerPlayer player : players) {
            if (player.hasDisconnected()) {
                continue;
            }
            UUID id = player.getUUID();
            PlayerState st = states.computeIfAbsent(id, k -> new PlayerState());
            st.lastName = player.getScoreboardName();

            boolean releasing = now < st.releaseUntil;
            int tension;
            if (releasing) {
                tension = 0;
            } else {
                tension = computeTension(player, players, now);
            }
            st.tension = tension;
            fearBars.update(player, tension, config);

            if (releasing || !config.scenesEnabled) {
                continue;
            }
            long gapMs = Math.max(0, config.sceneCooldownSeconds) * 1000L;
            if (now - st.lastSceneAt < gapMs) {
                continue;
            }
            HorrorScenes.Result result = scenes.runForPlayer(server, player, tension, config, st.lastScene);
            if (result.kind == HorrorScenes.Kind.NONE) {
                continue;
            }
            st.lastSceneAt = now;
            st.lastScene = result.scene;
            if (result.kind == HorrorScenes.Kind.PEAK || HorrorScenes.isHeavy(result.scene)) {
                int min = Math.max(0, config.releaseMinSeconds);
                int max = Math.max(min, config.releaseMaxSeconds);
                int seconds = min + (max > min ? ThreadLocalRandom.current().nextInt(max - min + 1) : 0);
                st.releaseUntil = now + seconds * 1000L;
                st.tension = 0;
                fearBars.update(player, 0, config);
                LOG.info("[DIRECTOR] {} scene={} kind={} tension={} release={}s", st.lastName, result.scene, result.kind, tension, seconds);
            } else {
                LOG.info("[DIRECTOR] {} scene={} kind={} tension={}", st.lastName, result.scene, result.kind, tension);
            }
        }
    }

    public int computeTension(ServerPlayer player, List<ServerPlayer> players, long now) {
        int t = 0;
        double y = player.getY();
        if (y < 50.0) {
            t += 25;
        }
        if (y < 10.0) {
            t += 15;
        }
        ServerLevel level = player.serverLevel();
        long dayTime = level.getDayTime() % 24000L;
        if (dayTime < 0) {
            dayTime += 24000L;
        }
        if (dayTime >= 13000L && dayTime <= 23000L) {
            t += 20;
        }
        if (player.getHealth() <= 10.0f) {
            t += 20;
        }
        if (isAlone(player, players)) {
            t += 20;
        }
        Long alertAt = alertTimes.get(player.getUUID());
        if (alertAt != null && now - alertAt <= Math.max(0, config.alertWindowSeconds) * 1000L) {
            t += 15;
        }
        return Math.max(0, Math.min(100, t));
    }

    private boolean isAlone(ServerPlayer player, List<ServerPlayer> players) {
        double maxDist = config.aloneDistance;
        double maxDistSq = maxDist * maxDist;
        for (ServerPlayer other : players) {
            if (other == player || other.hasDisconnected()) {
                continue;
            }
            if (other.serverLevel() == player.serverLevel() && player.distanceToSqr(other) <= maxDistSq) {
                return false;
            }
        }
        return true;
    }

    public void removePlayer(ServerPlayer player) {
        if (player == null) {
            return;
        }
        fearBars.removePlayer(player);
        UUID id = player.getUUID();
        states.remove(id);
        alertTimes.remove(id);
    }

    public void shutdown(MinecraftServer server) {
        fearBars.clearAll();
        scenes.shutdown(server);
        states.clear();
        alertTimes.clear();
    }
}
