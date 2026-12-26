# ENTITY_0: Unseen

Server-side Forge 1.20.1 horror tension director. It needs no Python, no Ollama and no external bridge.
Simple Voice Chat is optional: without it the mod still starts and works.

## Features

- Recalculates a personal `tension` (0..100) for every online player every 15 seconds (300 ticks):
  - `Y < 50`: +25, and `Y < 10`: +15 more;
  - night (`13000 <= dayTime % 24000 <= 23000`): +20;
  - health `<= 10.0`: +20;
  - alone on the server or farther than 35 blocks from the nearest player: +20;
  - recent death, chat message or voice fragment within 45 seconds: +15.
- Personal fear bar (`ServerBossEvent`, overlay `Notched_10`):
  - tension < 20: hidden;
  - 20..44: white `UNEASE`;
  - 45..69: yellow `DREAD`;
  - 70..100: red `FEAR`.
- Silent physical scenes (no chat messages), run through server commands from the player:
  - 45 <= tension < 70: quiet hints with 35% chance (`watcher`, `soul_swap`, `door_step`, `break_torches`);
  - 70 <= tension < 85: physical scenes (`seal_exit`, `dig_tunnel`, `crack_floor`, `break_torches`);
  - tension >= 85: peak (`summon_anomaly` or `seal_exit` + `break_torches`).
- Scene cooldown for one player: 180 seconds. After a heavy or peak scene: release window 300..480 seconds, tension resets to 0.
- Tagged figures (`entity0_anomaly`, `entity0_hint`) are removed automatically after 8..10 seconds, on player logout and on server stop.
- Optional Simple Voice Chat plugin: saves speech fragments as 16 kHz mono WAV files into `config/entity0_unseen/voice_queue/`.

## Config

`config/entity0_unseen/config.json` is created at the first start. It contains the master switch,
scene switch, interval, thresholds (45/70/85), cooldown, release range and an optional `bridgeUrl`
(empty by default).

## Build

Run `build.bat`. It needs JDK 17 and the installed server libraries from
`C:\Users\User\Desktop\HorrorGoatServer\libraries` (including the optional voicechat jar in `mods/`
for compile-time API only).

The build:
1. Remaps the Minecraft and Forge server jars to official names with ForgeAutoRenamingTool (ART).
2. Compiles `src/main/java/com/entity0/unseen/*.java` with `javac --release 17`.
3. Remaps the compiled classes back to SRG names (production Forge 1.20.1 runtime).
4. Packs `dist/entity0_unseen-forge-1.20.1-1.0.0.jar`.

Mappings in `mapping/` are joined from the installed Mojang mappings and the MCP config
(official <-> SRG, names only).

## Install

Copy `dist/entity0_unseen-forge-1.20.1-1.0.0.jar` into the server `mods/` folder and restart the server.
