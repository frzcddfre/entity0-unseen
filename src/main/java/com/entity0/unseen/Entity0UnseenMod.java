package com.entity0.unseen;

import com.mojang.logging.LogUtils;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.ServerChatEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;

/**
 * ENTITY_0: Unseen - server side tension director.
 * Works fully offline (no Python, no Ollama). Simple Voice Chat is optional.
 */
@Mod("entity0_unseen")
public class Entity0UnseenMod {
    public static final String MOD_ID = "entity0_unseen";
    private static final Logger LOG = LogUtils.getLogger();

    private static Entity0UnseenMod instance;

    private final ModConfig config;
    private final FearBarManager fearBars;
    private final HorrorScenes scenes;
    private final TensionDirector director;

    public Entity0UnseenMod() {
        this.config = ModConfig.load();
        this.fearBars = new FearBarManager();
        this.scenes = new HorrorScenes();
        this.director = new TensionDirector(config, fearBars, scenes);
        instance = this;

        MinecraftForge.EVENT_BUS.register(this);

        if (ModList.get().isLoaded("voicechat")) {
            try {
                OptionalVoiceHook.prepareQueue();
                LOG.info("ENTITY_0: Unseen: Simple Voice Chat found, voice capture is available");
            } catch (Throwable t) {
                LOG.warn("ENTITY_0: Unseen: voice hook is not available", t);
            }
        } else {
            LOG.info("ENTITY_0: Unseen: Simple Voice Chat not loaded, running without voice capture");
        }
        LOG.info("ENTITY_0: Unseen: tension director ready (enabled={}, scenes={}, interval={}s)",
                config.enabled, config.scenesEnabled, config.tensionIntervalSeconds);
    }

    public static void noteVoiceActivity(java.util.UUID playerId) {
        Entity0UnseenMod mod = instance;
        if (mod != null && playerId != null) {
            mod.director.noteAlert(playerId);
        }
    }

    public static ModConfig config() {
        Entity0UnseenMod mod = instance;
        return mod != null ? mod.config : null;
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            director.onServerTick(event.getServer());
        }
    }

    @SubscribeEvent
    public void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            director.removePlayer(player);
        }
    }

    @SubscribeEvent
    public void onServerStopping(ServerStoppingEvent event) {
        director.shutdown(event.getServer());
    }

    @SubscribeEvent
    public void onServerChat(ServerChatEvent event) {
        ServerPlayer player = event.getPlayer();
        if (player != null) {
            director.noteAlert(player);
        }
    }

    @SubscribeEvent
    public void onLivingDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            director.noteAlert(player);
        }
    }
}
