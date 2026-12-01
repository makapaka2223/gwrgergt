package pl.obsidianfarm;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

public class ObsidianConfigScreen extends Screen {
    private final Screen parent;
    private ButtonWidget toggleBtn;

    public ObsidianConfigScreen(Screen parent) {
        super(Text.literal("Farma obsydianu - ustawienia"));
        this.parent = parent;
    }

    private int baseY() {
        return this.height / 2 - 90;
    }

    private void addRow(int rowY, Runnable minus, Runnable plus) {
        int cx = this.width / 2;
        addDrawableChild(ButtonWidget.builder(Text.literal("-"), b -> minus.run())
                .dimensions(cx - 100, rowY, 20, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("+"), b -> plus.run())
                .dimensions(cx + 80, rowY, 20, 20).build());
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        int y = baseY();

        toggleBtn = addDrawableChild(ButtonWidget.builder(Text.empty(), b -> {
            ObsidianConfig.depositEnabled = !ObsidianConfig.depositEnabled;
            refresh();
        }).dimensions(cx - 100, y, 200, 20).build());

        // ile stackow
        addRow(y + 40,
                () -> ObsidianConfig.thresholdStacks = ObsidianConfig.clamp(ObsidianConfig.thresholdStacks - 1, 1, 36),
                () -> ObsidianConfig.thresholdStacks = ObsidianConfig.clamp(ObsidianConfig.thresholdStacks + 1, 1, 36));

        // promien skrzynki
        addRow(y + 80,
                () -> ObsidianConfig.chestRadius = ObsidianConfig.clamp(ObsidianConfig.chestRadius - 1, 2, 24),
                () -> ObsidianConfig.chestRadius = ObsidianConfig.clamp(ObsidianConfig.chestRadius + 1, 2, 24));

        // ktory home od lewej
        addRow(y + 120,
                () -> ObsidianConfig.homeFromLeft = ObsidianConfig.clamp(ObsidianConfig.homeFromLeft - 1, 1, 9),
                () -> ObsidianConfig.homeFromLeft = ObsidianConfig.clamp(ObsidianConfig.homeFromLeft + 1, 1, 9));

        // konkretny slot (-1 = auto)
        addRow(y + 160,
                () -> ObsidianConfig.homeSlot = ObsidianConfig.clamp(ObsidianConfig.homeSlot - 1, -1, 53),
                () -> ObsidianConfig.homeSlot = ObsidianConfig.clamp(ObsidianConfig.homeSlot + 1, -1, 53));

        addDrawableChild(ButtonWidget.builder(Text.literal("Gotowe"), b -> close())
                .dimensions(cx - 100, y + 195, 200, 20).build());

        refresh();
    }

    private void refresh() {
        toggleBtn.setMessage(Text.literal("Odkladanie do skrzynki: "
                + (ObsidianConfig.depositEnabled ? "TAK" : "NIE")));
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        int cx = this.width / 2;
        int y = baseY();
        context.drawCenteredTextWithShadow(this.textRenderer, this.title, cx, y - 20, 0xFFFFFF);

        context.drawCenteredTextWithShadow(this.textRenderer, Text.literal("Odloz gdy mam: "
                + ObsidianConfig.thresholdStacks + " st. (" + ObsidianConfig.thresholdStacks * 64 + " szt.)"),
                cx, y + 46, 0xFFFFFF);
        context.drawCenteredTextWithShadow(this.textRenderer, Text.literal("Szukaj skrzynki w promieniu: "
                + ObsidianConfig.chestRadius + " blokow"), cx, y + 86, 0xFFFFFF);
        context.drawCenteredTextWithShadow(this.textRenderer, Text.literal("Menu /home: home nr (od lewej): "
                + ObsidianConfig.homeFromLeft), cx, y + 126, 0xFFFFFF);
        context.drawCenteredTextWithShadow(this.textRenderer, Text.literal("Menu /home: stały slot: "
                + (ObsidianConfig.homeSlot < 0 ? "AUTO" : String.valueOf(ObsidianConfig.homeSlot))),
                cx, y + 166, 0xFFFFFF);
    }

    @Override
    public void close() {
        ObsidianConfig.save();
        this.client.setScreen(parent);
    }
}
