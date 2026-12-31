package dev.polygonys.killeffect;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

import java.util.function.Supplier;

public class MenuScreen extends Screen {
    private static final int W = 240;
    private static final int H = 236;
    private final Screen parent;
    private int row;

    public MenuScreen(Screen parent) {
        super(Text.literal("Kill Effect"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        Config c = KillEffectClient.config;
        row = 0;
        option(() -> "Килл эффект: " + (c.enabled ? "ВКЛ" : "ВЫКЛ"), () -> c.enabled = !c.enabled);
        option(() -> "Эффект: " + Config.EFFECT_NAMES[c.effect], () -> {
            c.effect = (c.effect + 1) % Config.EFFECT_NAMES.length;
            clearAndInit();
        });
        option(() -> (c.effect == Config.GIFT ? "Подарок стоит: " : "Тело лежит: ") + c.lieTime + " сек", () -> c.lieTime = c.lieTime % 6 + 1);
        if (c.effect == Config.FLING) {
            option(() -> "Сила отброса: " + c.power + "%", () -> c.power = c.power >= 130 ? 80 : c.power + 10);
            option(() -> "Пролом в стене: " + (c.crater ? "ВКЛ" : "ВЫКЛ"), () -> c.crater = !c.crater);
            option(() -> "Борозда на полу: " + (c.furrow ? "ВКЛ" : "ВЫКЛ"), () -> c.furrow = !c.furrow);
            option(() -> "Следы держатся: " + c.marksTime + " сек", () -> c.marksTime = c.marksTime >= 30 ? 5 : c.marksTime + 5);
        }
        option(() -> "Звуки: " + (c.sounds ? "ВКЛ" : "ВЫКЛ"), () -> c.sounds = !c.sounds);
        option(() -> "Для PvP-серверов: " + (c.pvpMode ? "ВКЛ" : "ВЫКЛ"), () -> c.pvpMode = !c.pvpMode);
        option(() -> "Показать пример (в мире)", () -> {
            if (client.world != null) {
                c.save();
                client.setScreen(null);
                KillEffectClient.preview(client);
            }
        });
    }

    private void option(Supplier<String> label, Runnable action) {
        int y = (height - H) / 2 + 24 + row++ * 21;
        addDrawableChild(ButtonWidget.builder(Text.literal(label.get()), button -> {
            action.run();
            button.setMessage(Text.literal(label.get()));
        }).dimensions((width - W) / 2 + 10, y, W - 20, 19).build());
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        int x = (width - W) / 2;
        int y = (height - H) / 2;
        context.fill(x, y, x + W, y + H, 0xF0000000);
        context.fill(x, y, x + W, y + 1, 0xFFFFFFFF);
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, y + 9, 0xFFFFFFFF);
        super.render(context, mouseX, mouseY, delta);
    }

    @Override
    public void close() {
        KillEffectClient.config.save();
        client.setScreen(parent);
    }
}
