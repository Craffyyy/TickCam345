package tickcam;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.input.KeyInput;
import net.minecraft.text.Text;

public class RenameScreen extends Screen {
    private final Screen parent;
    private final Path file;
    private TextFieldWidget field;
    private String message = "Rename video";

    public RenameScreen(Screen parent, Path file) {
        super(Text.literal("Rename video"));
        this.parent = parent;
        this.file = file;
    }

    @Override
    protected void init() {
        field = new TextFieldWidget(textRenderer, width / 2 - 120, height / 2 - 20, 240, 20, Text.literal("Name"));
        field.setMaxLength(80);
        field.setText(file.getFileName().toString().replaceFirst("\\.mp4$", ""));
        addDrawableChild(field);
        setInitialFocus(field);
        addDrawableChild(new FlatWidget(width / 2 - 120, height / 2 + 8, 118, () -> "Save", () -> "", null,
                v -> save(), 0xFFFFD23F));
        addDrawableChild(new FlatWidget(width / 2 + 2, height / 2 + 8, 118, () -> "Cancel", () -> "", null,
                v -> close(), 0xFFFFD23F));
    }

    private void save() {
        String name = field.getText().replaceAll("[\\\\/:*?\"<>|]", "").trim();
        if (name.isEmpty()) { message = "Type a name first"; return; }
        Path target = file.resolveSibling(name + ".mp4");
        try {
            if (!target.equals(file)) Files.move(file, target);
            close();
        } catch (FileAlreadyExistsException e) {
            message = "That name is already used";
        } catch (IOException e) {
            message = "Could not rename, try again";
        }
    }

    @Override
    public boolean keyPressed(KeyInput input) {
        if (input.isEnter()) { save(); return true; }
        return super.keyPressed(input);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        context.drawCenteredTextWithShadow(textRenderer, message, width / 2, height / 2 - 38, 0xFFFFD23F);
        super.render(context, mouseX, mouseY, delta);
    }

    @Override
    public void close() { client.setScreen(parent); }

    @Override
    public boolean shouldPause() { return false; }
}
