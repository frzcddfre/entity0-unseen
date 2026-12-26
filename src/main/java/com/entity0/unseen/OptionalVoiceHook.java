package com.entity0.unseen;

import de.maxhenkel.voicechat.api.ForgeVoicechatPlugin;
import de.maxhenkel.voicechat.api.Player;
import de.maxhenkel.voicechat.api.VoicechatApi;
import de.maxhenkel.voicechat.api.VoicechatConnection;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.audio.AudioConverter;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.MicrophonePacketEvent;
import de.maxhenkel.voicechat.api.opus.OpusDecoder;
import de.maxhenkel.voicechat.api.packets.MicrophonePacket;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Optional Simple Voice Chat bridge. Loaded only when the "voicechat" mod is present,
 * so the mod runs fine without it (no ClassNotFoundException).
 * Decodes Opus frames to 16 kHz mono and saves short speech fragments as WAV files
 * into config/entity0_unseen/voice_queue/ for an external Whisper/AI bridge.
 */
@ForgeVoicechatPlugin
public class OptionalVoiceHook implements VoicechatPlugin {
    private static final Logger LOG = LoggerFactory.getLogger("Entity0UnseenVoice");
    private static final int TARGET_RATE = 16000;
    private static final int SOURCE_RATE = 48000;
    private static final int DOWNSAMPLE = SOURCE_RATE / TARGET_RATE;
    private static final int RMS_THRESHOLD = 400;
    private static final long SILENCE_FLUSH_MS = 1000L;
    private static final long MIN_SPEECH_MS = 400L;
    private static final long MAX_SEGMENT_MS = 12000L;
    private static final long STALE_FILE_MS = 60_000L;
    private static final int MIN_SAMPLES = (int) (TARGET_RATE * MIN_SPEECH_MS / 1000L);
    private static final int MAX_SAMPLES = (int) (TARGET_RATE * MAX_SEGMENT_MS / 1000L);
    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS").withZone(ZoneId.systemDefault());

    private final Map<UUID, PlayerVoice> states = new ConcurrentHashMap<>();
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "entity0-unseen-voice");
        t.setDaemon(true);
        return t;
    });

    private volatile VoicechatApi api;
    private volatile AudioConverter converter;
    private Path queueDir;
    private long lastCleanupMs;
    private long lastErrorLogMs;
    private boolean firstWavLogged;

    public OptionalVoiceHook() {
        this.queueDir = ModConfig.configDir().resolve("voice_queue");
        try {
            Files.createDirectories(queueDir);
        } catch (IOException e) {
            LOG.warn("ENTITY_0: Unseen: cannot create voice queue directory {}", queueDir, e);
        }
        scheduler.scheduleAtFixedRate(this::tick, 100L, 100L, TimeUnit.MILLISECONDS);
        LOG.info("ENTITY_0: Unseen: voice hook created, queue={}", queueDir);
    }

    /** Safe call from the mod constructor, only after ModList.get().isLoaded("voicechat"). */
    public static void prepareQueue() {
        try {
            Path dir = ModConfig.configDir().resolve("voice_queue");
            Files.createDirectories(dir);
        } catch (IOException e) {
            LOG.warn("ENTITY_0: Unseen: cannot prepare voice queue directory", e);
        }
    }

    @Override
    public String getPluginId() {
        return "entity0_unseen_voice";
    }

    @Override
    public void initialize(VoicechatApi api) {
        this.api = api;
        this.converter = api.getAudioConverter();
        LOG.info("ENTITY_0: Unseen: voice plugin initialized");
    }

    @Override
    public void registerEvents(EventRegistration registration) {
        registration.registerEvent(MicrophonePacketEvent.class, this::onMicrophone);
    }

    private boolean saveEnabled() {
        ModConfig cfg = Entity0UnseenMod.config();
        return cfg == null || cfg.saveVoiceFragments;
    }

    private void onMicrophone(MicrophonePacketEvent event) {
        try {
            if (!saveEnabled()) {
                return;
            }
            VoicechatConnection connection = event.getSenderConnection();
            if (connection == null) {
                return;
            }
            Player player = connection.getPlayer();
            if (player == null) {
                return;
            }
            MicrophonePacket packet = event.getPacket();
            if (packet == null) {
                return;
            }
            byte[] opus = packet.getOpusEncodedData();
            if (opus == null || opus.length == 0) {
                return;
            }
            UUID id = player.getUuid();
            String nick = "Player_" + id.toString().replace("-", "").substring(0, 8);
            Object rawPlayer = player.getPlayer();
            if (rawPlayer instanceof net.minecraft.server.level.ServerPlayer serverPlayer) {
                nick = sanitizeName(serverPlayer.getScoreboardName());
            }
            PlayerVoice state = states.computeIfAbsent(id, PlayerVoice::new);
            state.nick = nick;
            short[] ready = null;
            synchronized (state) {
                if (state.decoder == null || state.decoder.isClosed()) {
                    state.decoder = api.createDecoder();
                }
                short[] pcm;
                try {
                    pcm = state.decoder.decode(opus);
                } catch (Throwable decodeError) {
                    try {
                        state.decoder.resetState();
                    } catch (Throwable ignored) {
                    }
                    return;
                }
                if (pcm != null && pcm.length > 0) {
                    ready = state.onPcm48(pcm, System.currentTimeMillis());
                }
            }
            if (ready != null) {
                submit(state, ready);
            }
        } catch (Throwable t) {
            long now = System.currentTimeMillis();
            if (now - lastErrorLogMs > 5000L) {
                lastErrorLogMs = now;
                LOG.warn("ENTITY_0: Unseen: voice packet handling failed", t);
            }
        }
    }

    private void tick() {
        try {
            long now = System.currentTimeMillis();
            for (PlayerVoice state : states.values()) {
                short[] ready;
                synchronized (state) {
                    ready = state.pollFlush(now);
                }
                if (ready != null) {
                    submit(state, ready);
                }
            }
            if (now - lastCleanupMs >= 5000L) {
                lastCleanupMs = now;
                cleanupOldFiles(now);
            }
        } catch (Throwable t) {
            long now = System.currentTimeMillis();
            if (now - lastErrorLogMs > 5000L) {
                lastErrorLogMs = now;
                LOG.warn("ENTITY_0: Unseen: voice tick failed", t);
            }
        }
    }

    private void submit(PlayerVoice state, short[] samples16k) {
        Entity0UnseenMod.noteVoiceActivity(state.playerId);
        try {
            Files.createDirectories(queueDir);
            String base = STAMP.format(Instant.now()) + "_" + sanitizeName(state.nick);
            Path tmp = queueDir.resolve(base + ".wav.tmp");
            Path target = queueDir.resolve(base + ".wav");
            byte[] wav = toWav(samples16k, TARGET_RATE);
            Files.write(tmp, wav);
            try {
                Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException atomicFailed) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
            if (!firstWavLogged) {
                firstWavLogged = true;
                LOG.info("ENTITY_0: Unseen: first voice WAV saved -> {} ({} bytes)", target, wav.length);
            }
        } catch (Throwable t) {
            LOG.warn("ENTITY_0: Unseen: cannot write voice WAV for {}", state.nick, t);
        }
    }

    private void cleanupOldFiles(long now) {
        if (queueDir == null) {
            return;
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(queueDir)) {
            for (Path path : stream) {
                String name = path.getFileName().toString().toLowerCase();
                if (!name.endsWith(".wav") && !name.endsWith(".wav.tmp")) {
                    continue;
                }
                try {
                    long mtime = Files.getLastModifiedTime(path).toMillis();
                    if (now - mtime > STALE_FILE_MS) {
                        Files.deleteIfExists(path);
                    }
                } catch (IOException ignored) {
                }
            }
        } catch (IOException ignored) {
        }
    }

    private static String sanitizeName(String raw) {
        if (raw == null) {
            return "Player";
        }
        String cleaned = raw.replaceAll("[^A-Za-z0-9_]", "_");
        if (cleaned.isEmpty()) {
            cleaned = "Player";
        }
        return cleaned.length() > 16 ? cleaned.substring(0, 16) : cleaned;
    }

    private static byte[] toWav(short[] samples, int rate) {
        int dataSize = samples.length * 2;
        ByteBuffer buf = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN);
        buf.put(new byte[]{'R', 'I', 'F', 'F'});
        buf.putInt(36 + dataSize);
        buf.put(new byte[]{'W', 'A', 'V', 'E'});
        buf.put(new byte[]{'f', 'm', 't', ' '});
        buf.putInt(16);
        buf.putShort((short) 1);
        buf.putShort((short) 1);
        buf.putInt(rate);
        buf.putInt(rate * 2);
        buf.putShort((short) 2);
        buf.putShort((short) 16);
        buf.put(new byte[]{'d', 'a', 't', 'a'});
        buf.putInt(dataSize);
        for (short s : samples) {
            buf.putShort(s);
        }
        return buf.array();
    }

    private static final class PlayerVoice {
        final UUID playerId;
        volatile String nick;
        OpusDecoder decoder;
        boolean recording;
        int len;
        long lastVoiceAt;
        short[] buffer = new short[1024];

        PlayerVoice(UUID playerId) {
            this.playerId = playerId;
            this.nick = "Player";
        }

        short[] onPcm48(short[] pcm48, long now) {
            int frameLen = pcm48.length / DOWNSAMPLE;
            if (frameLen <= 0) {
                return null;
            }
            short[] frame = new short[frameLen];
            long sum = 0;
            for (int i = 0; i < frameLen; i++) {
                int base = i * DOWNSAMPLE;
                int avg = (pcm48[base] + pcm48[base + 1] + pcm48[base + 2]) / 3;
                short v = (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, avg));
                frame[i] = v;
                sum += (long) v * v;
            }
            double rms = Math.sqrt(sum / (double) frameLen);
            boolean speech = rms >= RMS_THRESHOLD;
            if (!recording) {
                if (!speech) {
                    return null;
                }
                recording = true;
                len = 0;
            }
            if (speech) {
                lastVoiceAt = now;
            }
            return append(frame);
        }

        private short[] append(short[] frame) {
            if (len + frame.length > MAX_SAMPLES) {
                int room = Math.max(0, MAX_SAMPLES - len);
                if (room > 0) {
                    ensureCapacity(len + room);
                    System.arraycopy(frame, 0, buffer, len, room);
                    len += room;
                }
                return copyAndReset();
            }
            ensureCapacity(len + frame.length);
            System.arraycopy(frame, 0, buffer, len, frame.length);
            len += frame.length;
            if (len >= MAX_SAMPLES) {
                return copyAndReset();
            }
            return null;
        }

        short[] pollFlush(long now) {
            if (!recording) {
                return null;
            }
            if (now - lastVoiceAt < SILENCE_FLUSH_MS) {
                return null;
            }
            if (len >= MIN_SAMPLES) {
                return copyAndReset();
            }
            recording = false;
            len = 0;
            return null;
        }

        private short[] copyAndReset() {
            short[] out = new short[len];
            System.arraycopy(buffer, 0, out, 0, len);
            recording = false;
            len = 0;
            return out;
        }

        private void ensureCapacity(int needed) {
            if (needed <= buffer.length) {
                return;
            }
            int size = Math.max(needed, Math.min(MAX_SAMPLES, buffer.length * 2));
            short[] next = new short[size];
            System.arraycopy(buffer, 0, next, 0, len);
            buffer = next;
        }
    }
}
