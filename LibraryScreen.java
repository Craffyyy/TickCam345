package tickcam;

import java.nio.file.Path;
import java.util.List;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

/** The list of saved recordings: click one to preview it, or rename it. */
public class LibraryScreen extends Screen {
    private final Screen parent;
    private int page, pages, count;

    public LibraryScreen(Screen parent) {
        super(Text.literal("Recordings"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        List<Path> videos = Recorder.videos();
        count = videos.size();
        int rows = Math.max(1, (height - 72) / 25);
        pages = Math.max(1, (count + rows - 1) / rows);
        page = Math.min(page, pages - 1);
        int x = width / 2 - 150;
        for (int i = page * rows; i < Math.min(count, (page + 1) * rows); i++) {
            Path file = videos.get(i);
            String name = textRenderer.trimToWidth(file.getFileName().toString().replaceFirst("\\.mp4$", ""), 150);
            String size = Math.max(1, file.toFile().length() / 1_000_000) + " MB  \u25B6";
            int y = 32 + (i - page * rows) * 25;
            button(x, y, 232, name, size, () -> client.setScreen(new PlayerScreen(this, file)));
            button(x + 236, y, 64, "Rename", "", () -> client.setScreen(new RenameScreen(this, file)));
        }
        button(x, height - 30, 96, "< Previous", "", () -> { page = Math.max(0, page - 1); clearAndInit(); });
        button(x + 102, height - 30, 96, "Back", "", () -> client.setScreen(parent));
        button(x + 204, height - 30, 96, "Next >", "", () -> { page++; clearAndInit(); });
    }

    private void button(int x, int y, int w, String label, String value, Runnable action) {
        addDrawableChild(new FlatWidget(x, y, w, () -> label, () -> value, null, v -> action.run(), 0xFFFFD23F));
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        String title = count == 0 ? "No recordings yet" : "Recordings  " + (page + 1) + "/" + pages;
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 14, 0xFFFFD23F);
        super.render(context, mouseX, mouseY, delta);
    }

    @Override
    public void close() { client.setScreen(parent); }

    @Override
    public boolean shouldPause() { return false; }
}
