package com.entity0.unseen;

import com.mojang.logging.LogUtils;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Physical horror scenes, executed through server commands from the player source.
 * No scene writes anything to the chat.
 */
public class HorrorScenes {
    public static final String ANOMALY_TAG = "entity0_anomaly";
    public static final String HINT_TAG = "entity0_hint";

    public static final String[] QUIET_HINTS = {"watcher", "soul_swap", "door_step", "break_torches"};
    public static final String[] PHYSICAL_SCENES = {"seal_exit", "dig_tunnel", "crack_floor", "break_torches"};
    public static final String[] HEAVY_SCENES = {"dig_tunnel", "seal_exit", "summon_anomaly"};

    private static final String NAME_NBT = "{\"text\":\"ENTITY_0\",\"color\":\"dark_red\"}";
    private static final String ARMOR_NBT =
            "ArmorItems:[{id:\"minecraft:leather_boots\",Count:1b,tag:{display:{color:0}}},"
                    + "{id:\"minecraft:leather_leggings\",Count:1b,tag:{display:{color:0}}},"
                    + "{id:\"minecraft:leather_chestplate\",Count:1b,tag:{display:{color:0}}},"
                    + "{id:\"minecraft:wither_skeleton_skull\",Count:1b}]";
    private static final Logger LOG = LogUtils.getLogger();

    /** Result kinds of a director decision. */
    public enum Kind { NONE, HINT, SCENE, PEAK }

    public static final class Result {
        public final Kind kind;
        public final String scene;

        public Result(Kind kind, String scene) {
            this.kind = kind;
            this.scene = scene;
        }
    }

    private static final class Cleanup {
        final long dueAt;
        final String command;

        Cleanup(long dueAt, String command) {
            this.dueAt = dueAt;
            this.command = command;
        }
    }

    private final Random random = new Random();
    private final List<Cleanup> cleanups = new ArrayList<>();

    public Result runForPlayer(MinecraftServer server, ServerPlayer player, int tension, ModConfig config, String lastName) {
        if (server == null || player == null) {
            return new Result(Kind.NONE, "");
        }
        if (tension >= config.peakThreshold) {
            if (random.nextBoolean()) {
                execute(server, player, "summon_anomaly");
                schedule(server, 8000L + random.nextInt(2001), "/kill @e[tag=" + ANOMALY_TAG + "]");
                return new Result(Kind.PEAK, "summon_anomaly");
            }
            execute(server, player, "seal_exit");
            execute(server, player, "break_torches");
            return new Result(Kind.PEAK, "seal_exit+break_torches");
        }
        if (tension >= config.sceneThreshold) {
            String scene = pick(PHYSICAL_SCENES, lastName);
            execute(server, player, scene);
            if ("summon_anomaly".equals(scene)) {
                schedule(server, 8000L + random.nextInt(2001), "/kill @e[tag=" + ANOMALY_TAG + "]");
            }
            return new Result(Kind.SCENE, scene);
        }
        if (tension >= config.hintThreshold) {
            if (random.nextDouble() < config.hintChance) {
                String scene = pick(QUIET_HINTS, lastName);
                execute(server, player, scene);
                if ("watcher".equals(scene)) {
                    schedule(server, 8000L, "/kill @e[tag=" + HINT_TAG + "]");
                }
                return new Result(Kind.HINT, scene);
            }
        }
        return new Result(Kind.NONE, "");
    }

    public static boolean isHeavy(String scene) {
        if (scene == null) {
            return false;
        }
        for (String s : HEAVY_SCENES) {
            if (s.equals(scene)) {
                return true;
            }
        }
        if (scene.contains("+")) {
            for (String part : scene.split("\\+")) {
                for (String s : HEAVY_SCENES) {
                    if (s.equals(part)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private String pick(String[] pool, String lastName) {
        List<String> candidates = new ArrayList<>();
        for (String s : pool) {
            if (!s.equals(lastName)) {
                candidates.add(s);
            }
        }
        if (candidates.isEmpty()) {
            candidates.add(pool[random.nextInt(pool.length)]);
        }
        return candidates.get(random.nextInt(candidates.size()));
    }

    private void execute(MinecraftServer server, ServerPlayer player, String scene) {
        String target = player.getScoreboardName();
        List<String> commands = buildCommands(scene, target);
        CommandSourceStack source = player.createCommandSourceStack().withPermission(4).withSuppressedOutput();
        for (String command : commands) {
            String raw = command.startsWith("/") ? command.substring(1) : command;
            try {
                server.getCommands().performPrefixedCommand(source, raw);
            } catch (Throwable t) {
                LOG.warn("ENTITY_0: Unseen: scene command failed: {}", raw, t);
            }
        }
    }

    private void schedule(MinecraftServer server, long delayMs, String command) {
        cleanups.add(new Cleanup(System.currentTimeMillis() + delayMs, command));
    }

    /** Runs due cleanups; call this every server tick. */
    public void tick(MinecraftServer server) {
        if (server == null || cleanups.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        Iterator<Cleanup> it = cleanups.iterator();
        while (it.hasNext()) {
            Cleanup c = it.next();
            if (now >= c.dueAt) {
                it.remove();
                runConsole(server, c.command);
            }
        }
    }

    /** Removes all tagged scene figures immediately (server stop). */
    public void shutdown(MinecraftServer server) {
        cleanups.clear();
        if (server != null) {
            runConsole(server, "/kill @e[tag=" + ANOMALY_TAG + "]");
            runConsole(server, "/kill @e[tag=" + HINT_TAG + "]");
        }
    }

    private void runConsole(MinecraftServer server, String command) {
        String raw = command.startsWith("/") ? command.substring(1) : command;
        try {
            CommandSourceStack source = server.createCommandSourceStack().withPermission(4).withSuppressedOutput();
            server.getCommands().performPrefixedCommand(source, raw);
        } catch (Throwable t) {
            LOG.warn("ENTITY_0: Unseen: cleanup command failed: {}", raw, t);
        }
    }

    public static List<String> buildCommands(String scene, String target) {
        List<String> out = new ArrayList<>();
        String t = target;
        switch (scene.toLowerCase(Locale.ROOT)) {
            case "break_torches" -> {
                out.add("/execute at " + t + " run fill ~-9 ~-3 ~-9 ~9 ~4 ~9 minecraft:air replace minecraft:torch");
                out.add("/execute at " + t + " run fill ~-9 ~-3 ~-9 ~9 ~4 ~9 minecraft:air replace minecraft:wall_torch");
                out.add("/execute at " + t + " run fill ~-9 ~-3 ~-9 ~9 ~4 ~9 minecraft:air replace minecraft:lantern");
                out.add("/execute at " + t + " anchored eyes positioned ^ ^ ^4 run playsound minecraft:block.wood.break master " + t + " ~ ~ ~ 1 0.8");
            }
            case "dig_tunnel" -> {
                for (int d = 3; d < 15; d++) {
                    out.add("/execute at " + t + " rotated ~ 0 positioned ^ ^ ^" + d + " run fill ~ ~ ~ ~ ~1 ~ minecraft:air");
                }
                out.add("/execute at " + t + " rotated ~ 0 positioned ^ ^ ^14 run setblock ~ ~ ~ minecraft:soul_torch");
            }
            case "seal_exit" -> {
                out.add("/execute at " + t + " rotated ~ 0 positioned ^ ^ ^-2 run fill ~-1 ~ ~ ~1 ~2 ~ minecraft:cobbled_deepslate keep");
                out.add("/execute at " + t + " anchored eyes positioned ^ ^ ^-2 run playsound minecraft:block.deepslate.place master " + t + " ~ ~ ~ 1 0.8");
            }
            case "crack_floor" -> {
                out.add("/execute at " + t + " rotated ~ 0 positioned ^ ^ ^3 run fill ~ ~-1 ~ ~ ~-3 ~ minecraft:air");
                out.add("/execute at " + t + " anchored eyes positioned ^ ^ ^3 run playsound minecraft:block.stone.break master " + t + " ~ ~ ~ 1 0.8");
            }
            case "summon_anomaly" -> {
                String mob = Math.random() < 0.5 ? "minecraft:enderman" : "minecraft:iron_golem";
                String mobNbt = "{Tags:[\"" + ANOMALY_TAG + "\",\"" + ANOMALY_TAG + "_mob\"],Silent:1b,NoAI:1b,"
                        + "PersistenceRequired:1b,Invulnerable:1b,"
                        + "CustomName:'" + NAME_NBT + "',CustomNameVisible:1b,"
                        + "ActiveEffects:[{Id:14b,Amplifier:0b,Duration:400,ShowParticles:0b,ShowIcon:0b}]}";
                String mountNbt = "{Tags:[\"" + ANOMALY_TAG + "\",\"" + ANOMALY_TAG + "_mount\"],Invisible:1b,NoGravity:1b,"
                        + "Invulnerable:1b,Silent:1b," + ARMOR_NBT + "}";
                out.add("/execute at " + t + " rotated ~ 0 positioned ^ ^ ^4 run summon " + mob + " ~ ~ ~ " + mobNbt);
                out.add("/execute at " + t + " rotated ~ 0 positioned ^ ^ ^4 run summon minecraft:armor_stand ~ ~ ~ " + mountNbt);
                out.add("/execute at " + t + " rotated ~ 0 positioned ^ ^ ^4 run ride @e[tag=" + ANOMALY_TAG + "_mount,limit=1] mount @e[tag=" + ANOMALY_TAG + "_mob,limit=1]");
                out.add("/execute at " + t + " rotated ~ 0 positioned ^ ^ ^4 run particle minecraft:squid_ink ~ ~1 ~ 0.4 0.6 0.4 0.02 20 normal " + t);
            }
            case "door_step" -> {
                out.add("/execute at " + t + " anchored eyes positioned ^ ^ ^-3 run playsound minecraft:block.wooden_door.open master " + t + " ~ ~ ~ 0.9 0.8");
                out.add("/execute at " + t + " anchored eyes positioned ^ ^ ^-3 run playsound minecraft:block.stone.step master " + t + " ~ ~ ~ 0.9 0.9");
                out.add("/execute at " + t + " anchored eyes positioned ^ ^ ^-3 run playsound minecraft:block.stone.step master " + t + " ~ ~ ~ 0.9 0.8");
                out.add("/execute at " + t + " anchored eyes positioned ^ ^ ^-3 run playsound minecraft:block.stone.step master " + t + " ~ ~ ~ 0.9 0.7");
            }
            case "watcher" -> {
                String nbt = "{Tags:[\"" + HINT_TAG + "\"],Invisible:1b,NoGravity:1b,Invulnerable:1b,Silent:1b," + ARMOR_NBT + "}";
                out.add("/execute at " + t + " rotated ~ 0 positioned ^ ^ ^12 run summon minecraft:armor_stand ~ ~ ~ " + nbt);
            }
            case "soul_swap" -> {
                if (Math.random() < 0.5) {
                    out.add("/execute at " + t + " run fill ~-7 ~-3 ~-7 ~7 ~4 ~7 minecraft:soul_lantern replace minecraft:soul_torch");
                } else {
                    out.add("/execute at " + t + " run fill ~-7 ~-3 ~-7 ~7 ~4 ~7 minecraft:soul_torch replace minecraft:soul_lantern");
                }
                out.add("/execute at " + t + " anchored eyes positioned ^ ^ ^3 run playsound minecraft:particle.soul_escape master " + t + " ~ ~ ~ 0.7 0.7");
            }
            default -> {
                return out;
            }
        }
        return out;
    }
}
