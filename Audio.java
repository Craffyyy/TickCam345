package tickcam;

import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.client.sound.OggAudioStream;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.sound.SoundInstance;
import net.minecraft.client.sound.TickableSoundInstance;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.Identifier;

/** Logs every game sound with its GAME time, then mixes them at normal speed. */
public final class Audio {
    private static final int RATE = 48000;
    private static final List<Event> events = new ArrayList<>();

    private static final Map<Identifier, Future<Pcm>> files = new HashMap<>();
    private static final ExecutorService DECODER = Executors.newSingleThreadExecutor(task -> {
        Thread t = new Thread(task, "tickcam-sounds");
        t.setDaemon(true);
        return t;
    });

    record Pcm(float[] data, double step) { }

    record Key(double time, float left, float right, float pitch) { }

    static final class Event {
        SoundInstance sound;
        Future<Pcm> pcm;
        Identifier id;
        boolean loop;
        double end = -1;
        final List<Key> keys = new ArrayList<>();
    }

    static void clear() { events.clear(); files.clear(); }

    static List<Event> take() {
        List<Event> copy = new ArrayList<>(events);
        events.clear();
        return copy;
    }

    public static void played(SoundInstance sound) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (!Recorder.isRecording() || client.isPaused() || client.currentScreen instanceof TickCamScreen
                || sound.getSound() == null) return;
        Event e = new Event();
        e.sound = sound;
        e.id = sound.getSound().getLocation();
        e.loop = sound.isRepeatable();
        e.pcm = files.get(e.id);
        if (e.pcm == null) {
            try (InputStream in = client.getResourceManager().getResource(e.id).orElseThrow().getInputStream()) {
                byte[] ogg = in.readAllBytes();
                files.put(e.id, e.pcm = DECODER.submit(() -> decode(ogg)));
            } catch (IOException | NoSuchElementException ex) {
                return;
            }
        }
        e.keys.add(key(client, sound, Recorder.seconds()));
        events.add(e);
    }

    public static void stopped(SoundInstance sound) {
        for (Event e : events) if (e.sound == sound && e.end < 0) e.end = Recorder.seconds();
    }

    // Looping and changing sounds (elytra, minecart) keep their volume over time.
    static void update(MinecraftClient client, double now) {
        for (Event e : events) {
            if (e.end >= 0 || !(e.loop || e.sound instanceof TickableSoundInstance)) continue;
            if (e.sound instanceof TickableSoundInstance t && t.isDone()) { e.end = now; continue; }
            Key k = key(client, e.sound, now), last = e.keys.get(e.keys.size() - 1);
            if (Math.abs(k.left - last.left) + Math.abs(k.right - last.right) + Math.abs(k.pitch - last.pitch) > 0.02f) e.keys.add(k);
        }
    }

    private static Key key(MinecraftClient client, SoundInstance s, double time) {
        SoundCategory category = s.getCategory();
        double volume = client.options.getSoundVolumeOption(category).getValue();
        if (category != SoundCategory.MASTER) volume *= client.options.getSoundVolumeOption(SoundCategory.MASTER).getValue();
        float raw = s.getVolume();
        double gain = Math.min(1, raw) * volume, pan = 0;
        if (!s.isRelative() && s.getAttenuationType() != SoundInstance.AttenuationType.NONE && client.player != null) {
            double dx = s.getX() - client.player.getX(), dy = s.getY() - client.player.getEyeY(), dz = s.getZ() - client.player.getZ();
            double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
            gain *= Math.max(0, 1 - distance / (Math.max(raw, 1) * s.getSound().getAttenuation()));
            double yaw = Math.toRadians(client.player.getYaw());
            if (distance > 0.5) pan = (-dx * Math.cos(yaw) - dz * Math.sin(yaw)) / distance * 0.7;
        }
        float pitch = Math.max(0.5f, Math.min(2f, s.getPitch()));
        return new Key(time, (float) (gain * Math.min(1, 1 - pan)), (float) (gain * Math.min(1, 1 + pan)), pitch);
    }

    private static Pcm decode(byte[] ogg) throws IOException {
        try (OggAudioStream stream = new OggAudioStream(new ByteArrayInputStream(ogg))) {
            ShortBuffer in = stream.readAll().order(ByteOrder.nativeOrder()).asShortBuffer();
            int channels = stream.getFormat().getChannels();
            float[] data = new float[in.remaining() / channels];
            for (int i = 0; i < data.length; i++) data[i] = (in.get(i * channels) + in.get(i * channels + channels - 1)) / 65536f;
            return new Pcm(data, stream.getFormat().getSampleRate() / (double) RATE);
        }
    }

    static void mix(List<Event> list, double length, Path wav) throws IOException, InterruptedException {
        int frames = Math.max(1, (int) (length * RATE));
        float[] mix = new float[frames * 2];
        for (Event e : list) {
            Pcm pcm;
            try { pcm = e.pcm.get(); } catch (ExecutionException ex) { continue; }
            float[] data = pcm.data();
            if (data.length == 0) continue;
            int from = (int) (e.keys.get(0).time * RATE);
            int to = e.end < 0 ? frames : Math.min(frames, (int) (e.end * RATE));
            double position = 0;
            int k = 0;
            for (int i = from; i < to; i++) {
                while (k + 1 < e.keys.size() && e.keys.get(k + 1).time * RATE <= i) k++;
                if (position >= data.length) {
                    if (!e.loop) break;
                    position %= data.length;
                }
                Key key = e.keys.get(k);
                float v = data[(int) position];
                mix[i * 2] += v * key.left;
                mix[i * 2 + 1] += v * key.right;
                position += key.pitch * pcm.step();
            }
        }
        ByteBuffer out = ByteBuffer.allocate(44 + mix.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        out.put("RIFF".getBytes()).putInt(36 + mix.length * 2).put("WAVEfmt ".getBytes()).putInt(16)
                .putShort((short) 1).putShort((short) 2).putInt(RATE).putInt(RATE * 4)
                .putShort((short) 4).putShort((short) 16).put("data".getBytes()).putInt(mix.length * 2);
        for (float v : mix) out.putShort((short) (Math.max(-1, Math.min(1, v)) * 32767));
        Files.write(wav, out.array());
    }
}
