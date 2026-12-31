package tickcam;

import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import java.util.function.Supplier;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.narration.NarrationMessageBuilder;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.text.Text;

/** A flat button, or a slider when a position (0 to 1) is given. */
class FlatWidget extends ClickableWidget {
    private final Supplier<String> label, value;
    private final DoubleSupplier position;
    private final DoubleConsumer set;
    private final int accent;

    FlatWidget(int x, int y, int w, Supplier<String> label, Supplier<String> value,
            DoubleSupplier position, DoubleConsumer set, int accent) {
        super(x, y, w, 22, Text.literal(label.get()));
        this.label = label;
        this.value = value;
        this.position = position;
        this.set = set;
        this.accent = accent;
    }

    @Override
    protected void renderWidget(DrawContext context, int mouseX, int mouseY, float delta) {
        TextRenderer font = MinecraftClient.getInstance().textRenderer;
        round(context, getX(), getY(), width, height, isHovered() ? 0xFF332E20 : 0xFF232118);
        int textY = getY() + (position == null ? 7 : 4);
        context.drawTextWithShadow(font, label.get(), getX() + 10, textY, 0xFFFFFFFF);
        String v = value.get();
        context.drawTextWithShadow(font, v, getX() + width - 8 - font.getWidth(v), textY, accent);
        if (position == null) return;
        int left = getX() + 10, right = getX() + width - 8, y = getY() + 16;
        int knob = left + (int) ((right - left) * Math.max(0, Math.min(1, position.getAsDouble())));
        context.fill(left, y, right, y + 2, 0xFF3A404C);
        context.fill(left, y, knob, y + 2, accent);
        context.fill(knob - 2, y - 2, knob + 2, y + 4, 0xFFFFFFFF);
    }

    static void round(DrawContext c, int x, int y, int w, int h, int color) {
        c.fill(x + 3, y, x + w - 3, y + h, color);
        c.fill(x + 1, y + 1, x + 3, y + h - 1, color);
        c.fill(x + w - 3, y + 1, x + w - 1, y + h - 1, color);
        c.fill(x, y + 3, x + 1, y + h - 3, color);
        c.fill(x + w - 1, y + 3, x + w, y + h - 3, color);
    }

    private void apply(double mouseX) {
        set.accept(position == null ? 0 : Math.max(0, Math.min(1, (mouseX - getX() - 10) / (width - 18))));
    }

    @Override
    public void onClick(Click click, boolean doubled) { apply(click.x()); }

    @Override
    public void onDrag(Click click, double offsetX, double offsetY) {
        if (position != null) apply(click.x());
    }

    @Override
    protected void appendClickableNarrations(NarrationMessageBuilder builder) { appendDefaultNarrations(builder); }
}
