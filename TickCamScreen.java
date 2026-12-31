package tickcam;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.input.KeyInput;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import net.minecraft.util.Util;

public class TickCamScreen extends Screen {
    private static final int[] FPS = {30, 60, 90, 120, 144, 165, 200, 240};
    private final Screen parent;
    private KeyBinding waiting;

    public TickCamScreen(Screen parent) {
        super(Text.literal("TickCam"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int x = width / 2 - 120, y = height / 2 - 75;
        row(x, y, 240, () -> Recorder.isRecording() ? "\u25A0  STOP AND SAVE" : "\u25CF  START RECORDING",
                () -> key(TickCam.record), () -> {
                    if (client.world == null) return;
                    Recorder.toggle(client);
                    client.setScreen(null);
                });
        addDrawableChild(new FlatWidget(x, y + 25, 240, () -> "Video FPS", () -> "" + Recorder.fps,
                () -> index() / (FPS.length - 1.0),
                v -> { if (!Recorder.isRecording()) Recorder.fps = FPS[(int) Math.round(v * (FPS.length - 1))]; }, 0xFFFFD23F));
        addDrawableChild(new FlatWidget(x, y + 50, 240, () -> "Camera smoothing", () -> LookFilter.smoothing + "%",
                () -> LookFilter.smoothing / 100.0, v -> LookFilter.smoothing = (int) Math.round(v * 100), 0xFFFFD23F));
        addDrawableChild(new FlatWidget(x, y + 75, 240, () -> "Match my sensitivity", () -> LookFilter.match + "%",
                () -> LookFilter.match / 100.0, v -> LookFilter.match = (int) Math.round(v * 100), 0xFFFFD23F));
        row(x, y + 100, 118, () -> "Menu key", () -> key(TickCam.menu), () -> waiting = TickCam.menu);
        row(x + 122, y + 100, 118, () -> "Record key", () -> key(TickCam.record), () -> waiting = TickCam.record);
        row(x, y + 125, 240, () -> "Watch recordings", () -> "\u25B6", () -> {
            if (!Recorder.isRecording()) client.setScreen(new LibraryScreen(this));
        });
        row(x, y + 150, 240, () -> "Open videos folder", () -> "\u203A",
                () -> Util.getOperatingSystem().open(Recorder.folder()));
    }

    private void row(int x, int y, int w, java.util.function.Supplier<String> label,
            java.util.function.Supplier<String> value, Runnable action) {
        addDrawableChild(new FlatWidget(x, y, w, label, value, null, v -> action.run(), 0xFFFFD23F));
    }

    private String key(KeyBinding binding) {
        return waiting == binding ? "press..." : binding.getBoundKeyLocalizedText().getString();
    }

    @Override
    public boolean keyPressed(KeyInput input) {
        if (waiting == null) return super.keyPressed(input);
        if (!input.isEscape()) {
            waiting.setBoundKey(InputUtil.fromKeyCode(input));
            KeyBinding.updateKeysByCode();
            client.options.write();
        }
        waiting = null;
        return true;
    }

    private static int index() {
        for (int i = 0; i < FPS.length; i++) if (FPS[i] == Recorder.fps) return i;
        return 1;
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        int x = width / 2 - 130, y = height / 2 - 111;
        FlatWidget.round(context, x, y, 260, 222, 0xF0181611);
        context.drawTextWithShadow(textRenderer, "TickCam", x + 12, y + 14, 0xFFFFFFFF);
        int s = (int) Recorder.seconds();
        String status = Recorder.isRecording() ? String.format("\u25CF REC %02d:%02d", s / 60, s % 60) : "Ready";
        context.drawTextWithShadow(textRenderer, status, x + 248 - textRenderer.getWidth(status), y + 14, 0xFFFFD23F);
        // small, light credit: drawn at 60% size
        String credit = "By Craffy";
        context.getMatrices().pushMatrix();
        context.getMatrices().translate(x + 252 - textRenderer.getWidth(credit) * 0.6f, y + 213);
        context.getMatrices().scale(0.6f, 0.6f);
        context.drawText(textRenderer, credit, 0, 0, 0xFFD9D4C2, false);
        context.getMatrices().popMatrix();
        super.render(context, mouseX, mouseY, delta);
    }

    @Override
    public void close() { client.setScreen(parent); }

    @Override
    public void removed() { LookFilter.save(); }

    @Override
    public boolean shouldPause() { return false; }
}
