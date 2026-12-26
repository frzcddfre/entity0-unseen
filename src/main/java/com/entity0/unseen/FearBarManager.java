package com.entity0.unseen;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Personal fear bar for every online player.
 * Uses a ServerBossEvent with the Notched_10 overlay.
 * tension < 20: hidden; 20..44: white UNEASE; 45..69: yellow DREAD; 70..100: red FEAR.
 */
public class FearBarManager {
    private static final String TITLE_UNEASE = "UNEASE";
    private static final String TITLE_DREAD = "DREAD";
    private static final String TITLE_FEAR = "FEAR";
    private static final int DREAD_TENSION = 45;
    private static final int FEAR_TENSION = 70;

    private final Map<UUID, ServerBossEvent> bars = new HashMap<>();

    public void update(ServerPlayer player, int tension, ModConfig config) {
        if (player == null || player.hasDisconnected()) {
            return;
        }
        UUID id = player.getUUID();
        int unease = Math.max(0, Math.min(config.uneaseThreshold, DREAD_TENSION));
        ServerBossEvent bar = bars.get(id);
        if (tension < unease) {
            if (bar != null) {
                bar.setVisible(false);
                bar.setProgress(0.0f);
            }
            return;
        }
        if (bar == null) {
            bar = new ServerBossEvent(Component.literal(TITLE_UNEASE), BossEvent.BossBarColor.WHITE,
                    BossEvent.BossBarOverlay.NOTCHED_10);
            bar.setDarkenScreen(false);
            bar.setPlayBossMusic(false);
            bar.setCreateWorldFog(false);
            bar.addPlayer(player);
            bars.put(id, bar);
        }
        String title;
        BossEvent.BossBarColor color;
        if (tension >= config.peakThreshold) {
            title = TITLE_FEAR;
            color = BossEvent.BossBarColor.RED;
        } else if (tension >= config.sceneThreshold) {
            title = TITLE_FEAR;
            color = BossEvent.BossBarColor.RED;
        } else if (tension >= config.hintThreshold) {
            title = TITLE_DREAD;
            color = BossEvent.BossBarColor.YELLOW;
        } else {
            title = TITLE_UNEASE;
            color = BossEvent.BossBarColor.WHITE;
        }
        bar.setName(Component.literal(title));
        bar.setColor(color);
        bar.setProgress(Math.max(0.0f, Math.min(1.0f, tension / 100.0f)));
        bar.setVisible(true);
    }

    public void removePlayer(ServerPlayer player) {
        if (player == null) {
            return;
        }
        ServerBossEvent bar = bars.remove(player.getUUID());
        if (bar != null) {
            bar.setVisible(false);
            bar.removeAllPlayers();
        }
    }

    public void clearAll() {
        for (ServerBossEvent bar : bars.values()) {
            bar.setVisible(false);
            bar.removeAllPlayers();
        }
        bars.clear();
    }
}
