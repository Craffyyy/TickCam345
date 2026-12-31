package tickcam;

import static org.lwjgl.opengl.GL32C.*;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.texture.GlTexture;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

/** Plays saved recordings in game: FFmpeg decodes, we draw the frames and play the sound. */
public class PlayerScreen extends Screen {
    private static final int W = 1280, H = 720, RATE = 30;
    private static final Identifier ID = Identifier.of("tickcam", "player");
    private final List<Path> videos = new ArrayList<>();
    private NativeImageBackedTexture texture;
    private int index;
    private volatile double duration;
    private double offset;
    private volatile long startNanos;
    private long lastSeek;
    private java.nio.ByteBuffer upload;
    private boolean playing, seeking;
    private volatile int generation;
    private volatile byte[] latest;
    private volatile Process video, audio;

    private final Screen back;
    private final Path selected;

    public PlayerScreen(Screen back, Path selected) {
        super(Text.literal("TickCam player"));
        this.back = back;
        this.selected = selected;
    }

    @Override
    public void close() { client.setScreen(back); }

    @Override
    protected void init() {
        if (texture == null) {
            texture = new NativeImageBackedTexture(() -> "tickcam player", W, H, true);
            client.getTextureManager().registerTexture(ID, texture);
            videos.addAll(Recorder.videos());
            select(videos.indexOf(selected));
        }
        int x = width / 2 - 150, y = height - 56;
        addDrawableChild(new FlatWidget(x, y, 300, () -> time(position()), () -> time(duration),
                () -> duration == 0 ? 0 : position() / duration, v -> {
                    stop();
                    offset = v * duration;
                    playing = false;
                    seeking = true;
                }, 0xFFFFD23F));
        button(x, "Older", () -> select(index + 1));
        button(x + 76, "Play / Pause", this::toggle);
        button(x + 152, "Newer", () -> select(index - 1));
        button(x + 228, "Back", () -> client.setScreen(back));
    }

    private void button(int x, String label, Runnable action) {
        addDrawableChild(new FlatWidget(x, height - 30, 72, () -> label, () -> "", null, v -> action.run(), 0xFFFFD23F));
    }

    private static String time(double seconds) {
        return String.format("%02d:%02d", (int) seconds / 60, (int) seconds % 60);
    }

    private double position() {
        if (!playing || startNanos == 0) return offset;
        double t = offset + (System.nanoTime() - startNanos) / 1e9;
        return duration > 0 ? Math.min(duration, t) : t;
    }

    private void select(int i) {
        if (videos.isEmpty()) return;
        stop();
        index = Math.max(0, Math.min(videos.size() - 1, i));
        offset = 0;
        playing = false;
        duration = 0;
        Path file = videos.get(index);
        thread(() -> {
            try {
                Process p = new ProcessBuilder(Recorder.ffmpeg(), "-i", file.toString()).redirectErrorStream(true).start();
                Matcher m = Pattern.compile("Duration: (\\d+):(\\d+):([\\d.]+)")
                        .matcher(new String(p.getInputStream().readAllBytes()));
                if (m.find()) duration = Integer.parseInt(m.group(1)) * 3600 + Integer.parseInt(m.group(2)) * 60
                        + Double.parseDouble(m.group(3));
            } catch (IOException ignored) { }
        });
        start(false);
    }

    private void toggle() {
        boolean wasPlaying = playing;
        offset = position();
        stop();
        playing = !wasPlaying;
        if (playing && offset >= duration - 0.1) offset = 0;
        if (playing) start(true);
        else start(false);
    }

    private void start(boolean run) {
        if (videos.isEmpty()) return;
        String file = videos.get(index).toString(), at = "" + offset;
        int g = ++generation;
        startNanos = 0;
        thread(() -> {
            try {
                Process v = new ProcessBuilder(Recorder.ffmpeg(), "-v", "quiet", "-ss", at, "-i", file, "-an", "-vf",
                        "fps=" + RATE + ",scale=" + W + ":" + H + ":force_original_aspect_ratio=decrease,pad=" + W + ":" + H + ":-1:-1",
                        "-f", "rawvideo", "-pix_fmt", "rgba", "-").start();
                video = v;
                InputStream frames = v.getInputStream();
                long begin = 0;
                for (int n = 0; g == generation; n++) {
                    byte[] frame = frames.readNBytes(W * H * 4);
                    if (frame.length < W * H * 4) break;
                    if (n == 0) {
                        begin = System.nanoTime();
                        if (run && g == generation) {
                            startNanos = begin;
                            sound(g, file, at);
                        }
                    }
                    long wait = begin + n * 1_000_000_000L / RATE - System.nanoTime();
                    if (wait > 0) Thread.sleep(wait / 1_000_000);
                    if (g == generation) latest = frame;
                    if (!run) break;
                }
                v.destroy();
            } catch (IOException | InterruptedException ignored) { }
        });
    }

    private void sound(int g, String file, String at) throws IOException {
        Process a = new ProcessBuilder(Recorder.ffmpeg(), "-v", "quiet", "-ss", at, "-i", file, "-vn",
                "-f", "s16le", "-ar", "48000", "-ac", "2", "-").start();
        audio = a;
        InputStream sound = a.getInputStream();
        thread(() -> {
            AudioFormat format = new AudioFormat(48000, 16, 2, true, false);
            try (SourceDataLine line = AudioSystem.getSourceDataLine(format)) {
                line.open(format, 19200);
                line.start();
                byte[] buffer = new byte[4096];
                int n;
                while (g == generation && (n = sound.read(buffer)) > 0) line.write(buffer, 0, n - n % 4);
                if (g == generation) line.drain();
            } catch (Exception ignored) { }
            a.destroy();
        });
    }

    private static void thread(Runnable task) {
        Thread t = new Thread(task, "tickcam-player");
        t.setDaemon(true);
        t.start();
    }

    private void stop() {
        generation++;
        latest = null;
        if (video != null) video.destroy();
        if (audio != null) audio.destroy();
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        if (seeking && System.currentTimeMillis() - lastSeek > 200) {
            seeking = false;
            lastSeek = System.currentTimeMillis();
            start(false);
        }
        if (playing && duration > 0 && position() >= duration) {
            playing = false;
            offset = duration;
        }
        byte[] f = latest;
        if (f != null) {
            latest = null;
            if (upload == null) upload = org.lwjgl.BufferUtils.createByteBuffer(W * H * 4);
            upload.clear();
            upload.put(f).flip();
            int oldTex = glGetInteger(GL_TEXTURE_BINDING_2D), oldPbo = glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING);
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
            glBindTexture(GL_TEXTURE_2D, ((GlTexture) texture.getGlTexture()).getGlId());
            glPixelStorei(GL_UNPACK_ROW_LENGTH, 0);
            glPixelStorei(GL_UNPACK_SKIP_ROWS, 0);
            glPixelStorei(GL_UNPACK_SKIP_PIXELS, 0);
            glPixelStorei(GL_UNPACK_ALIGNMENT, 4);
            glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, W, H, GL_RGBA, GL_UNSIGNED_BYTE, upload);
            glBindTexture(GL_TEXTURE_2D, oldTex);
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, oldPbo);
        }
        int pw = Math.min(width - 40, (height - 88) * 16 / 9), ph = pw * 9 / 16;
        context.drawTexture(RenderPipelines.GUI_TEXTURED, ID, (width - pw) / 2, 24, 0f, 0f, pw, ph, W, H, W, H);
        String title = videos.isEmpty() ? "No recordings yet" : videos.get(index).getFileName().toString();
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 9, 0xFFFFFFFF);
        super.render(context, mouseX, mouseY, delta);
    }

    @Override
    public void removed() {
        stop();
        if (texture != null) client.getTextureManager().destroyTexture(ID);
        texture = null;
    }

    @Override
    public boolean shouldPause() { return false; }
}
