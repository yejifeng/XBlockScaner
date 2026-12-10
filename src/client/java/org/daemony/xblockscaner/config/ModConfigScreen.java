package org.daemony.xblockscaner.config;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.client.input.KeyInput;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;

import org.lwjgl.glfw.GLFW;

/**
 * 游戏内配置界面：残骸扫描总开关、扫描半径、HUD 显示高度、开关键与计数刷新键（支持组合键）。
 */
public class ModConfigScreen extends Screen {
    private static final int CAPTURE_TOGGLE = 1;
    private static final int CAPTURE_CLEAR = 2;

    private final Screen parent;
    private int listeningFor;
    private boolean captureConflict;

    public ModConfigScreen(Screen parent) {
        super(Text.literal("XBlockScaner 配置"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        int y = 45;

        addToggle(cx, y, "残骸扫描总开关", ModConfig.blockScanner(), ModConfig::setBlockScanner);
        y += 32;
        addSpinner(cx, y, "扫描半径", ModConfig.scanRadiusChunks(),
                ModConfig::setScanRadiusChunks, 1, 16, " 区块");
        y += 28;
        addKeyButton(cx, y, CAPTURE_TOGGLE, "开关键", ModConfig.toggleKeyCode(), ModConfig.toggleKeyMods());
        y += 24;
        addKeyButton(cx, y, CAPTURE_CLEAR, "计数刷新键", ModConfig.clearKeyCode(), ModConfig.clearKeyMods());
        y += 32;
        addDrawableChild(ButtonWidget.builder(Text.literal("§7[ - ]"), btn -> {
            if (ModConfig.hudHeightPercent() > 5) {
                ModConfig.setHudHeightPercent(ModConfig.hudHeightPercent() - 1);
                clearAndInit();
            }
        }).dimensions(cx - 120, y, 40, 20).build());
        addDrawableChild(new HudHeightSlider(cx - 80, y, 160, 20));
        addDrawableChild(ButtonWidget.builder(Text.literal("§a[ + ]"), btn -> {
            if (ModConfig.hudHeightPercent() < 95) {
                ModConfig.setHudHeightPercent(ModConfig.hudHeightPercent() + 1);
                clearAndInit();
            }
        }).dimensions(cx + 80, y, 40, 20).build());
        y += 24;

        addDrawableChild(ButtonWidget.builder(
                Text.literal("完成"),
                btn -> close()
        ).dimensions(cx - 50, y, 100, 20).build());
    }

    private void addKeyButton(int cx, int y, int captureTarget, String label, int keyCode, int mods) {
        String text;
        if (listeningFor == captureTarget) {
            text = captureConflict
                    ? "§c组合已被占用，请按其它组合（Esc 取消）"
                    : "§e按下新按键组合...（Esc 取消）";
        } else {
            text = label + ": §b" + bindingName(keyCode, mods);
        }
        addDrawableChild(ButtonWidget.builder(Text.literal(text), btn -> {
            listeningFor = captureTarget;
            captureConflict = false;
            clearAndInit();
        }).dimensions(cx - 120, y, 240, 20).build());
    }

    private static String keyName(int keyCode) {
        InputUtil.Key key = InputUtil.Type.KEYSYM.createFromCode(keyCode);
        return key == null ? "未知" : key.getLocalizedText().getString();
    }

    private static String bindingName(int keyCode, int mods) {
        StringBuilder sb = new StringBuilder();
        if ((mods & ModConfig.MOD_CTRL) != 0) sb.append("Ctrl+");
        if ((mods & ModConfig.MOD_ALT) != 0) sb.append("Alt+");
        if ((mods & ModConfig.MOD_SHIFT) != 0) sb.append("Shift+");
        return sb.append(keyName(keyCode)).toString();
    }

    /** GLFW 修饰键位 → ModConfig 修饰键位 */
    private static int modsOf(int glfwMods) {
        int mods = 0;
        if ((glfwMods & GLFW.GLFW_MOD_CONTROL) != 0) mods |= ModConfig.MOD_CTRL;
        if ((glfwMods & GLFW.GLFW_MOD_ALT) != 0) mods |= ModConfig.MOD_ALT;
        if ((glfwMods & GLFW.GLFW_MOD_SHIFT) != 0) mods |= ModConfig.MOD_SHIFT;
        return mods;
    }

    /** 纯修饰键按下时不计入绑定，等待主键 */
    private static boolean isModifierKey(int keyCode) {
        return keyCode == GLFW.GLFW_KEY_LEFT_CONTROL || keyCode == GLFW.GLFW_KEY_RIGHT_CONTROL
                || keyCode == GLFW.GLFW_KEY_LEFT_ALT || keyCode == GLFW.GLFW_KEY_RIGHT_ALT
                || keyCode == GLFW.GLFW_KEY_LEFT_SHIFT || keyCode == GLFW.GLFW_KEY_RIGHT_SHIFT
                || keyCode == GLFW.GLFW_KEY_LEFT_SUPER || keyCode == GLFW.GLFW_KEY_RIGHT_SUPER;
    }

    /** HUD 显示高度滑块：5%~95%，名称与百分值常显 */
    private static class HudHeightSlider extends SliderWidget {
        HudHeightSlider(int x, int y, int width, int height) {
            super(x, y, width, height, Text.empty(), (ModConfig.hudHeightPercent() - 5) / 90.0);
        }

        private int currentPercent() {
            return 5 + (int) Math.round(value * 90);
        }

        @Override
        protected void updateMessage() {
            // SliderWidget 自带消息默认只在悬停/聚焦时绘制，这里改为自绘常显
            setMessage(Text.empty());
        }

        @Override
        protected void applyValue() {
            ModConfig.setHudHeightPercentNoSave(currentPercent());
        }

        @Override
        public void renderWidget(DrawContext context, int mouseX, int mouseY, float delta) {
            super.renderWidget(context, mouseX, mouseY, delta);
            context.drawCenteredTextWithShadow(MinecraftClient.getInstance().textRenderer,
                    Text.literal("HUD显示高度: " + currentPercent() + "%"),
                    getX() + getWidth() / 2, getY() + (getHeight() - 8) / 2, 0xFFFFFFFF);
        }
    }

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        // 点击任意控件（含捕获按钮本身）先结束按键监听；捕获按钮随后会重新进入监听
        listeningFor = 0;
        captureConflict = false;
        return super.mouseClicked(click, doubled);
    }

    @Override
    public boolean keyPressed(KeyInput input) {
        if (listeningFor != 0) {
            int code = input.key();
            if (code == GLFW.GLFW_KEY_ESCAPE) {
                listeningFor = 0;
                captureConflict = false;
                clearAndInit();
                return true;
            }
            if (isModifierKey(code)) return true;
            int mods = modsOf(input.modifiers());
            // 与另一功能完全相同的「键 + 修饰键」组合不可用：忽略输入并保持监听
            boolean conflicts = listeningFor == CAPTURE_TOGGLE
                    ? code == ModConfig.clearKeyCode() && mods == ModConfig.clearKeyMods()
                    : code == ModConfig.toggleKeyCode() && mods == ModConfig.toggleKeyMods();
            if (conflicts) {
                captureConflict = true;
                clearAndInit();
                return true;
            }
            if (listeningFor == CAPTURE_TOGGLE) {
                ModConfig.setToggleBinding(code, mods);
            } else {
                ModConfig.setClearBinding(code, mods);
            }
            listeningFor = 0;
            captureConflict = false;
            clearAndInit();
            return true;
        }
        return super.keyPressed(input);
    }

    private void addToggle(int cx, int y, String label, boolean current,
                           java.util.function.Consumer<Boolean> setter) {
        addDrawableChild(ButtonWidget.builder(
                Text.literal((current ? "§a[✓] " : "§c[✗] ") + label),
                btn -> {
                    setter.accept(!current);
                    clearAndInit();
                }
        ).dimensions(cx - 120, y, 240, 20).build());
    }

    private void addSpinner(int cx, int y, String name, int value,
                            java.util.function.Consumer<Integer> setter,
                            int min, int max, String unit) {
        addDrawableChild(ButtonWidget.builder(Text.literal("§7[ - ]"),
                btn -> { if (value > min) { setter.accept(value - 1); clearAndInit(); } }
        ).dimensions(cx - 90, y, 40, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal(name + ": " + value + unit), btn -> {}
        ).dimensions(cx - 50, y, 100, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("§a[ + ]"),
                btn -> { if (value < max) { setter.accept(value + 1); clearAndInit(); } }
        ).dimensions(cx + 50, y, 40, 20).build());
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        context.fill(0, 0, width, height, 0x80000000);
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer, "XBlockScaner 配置",
                width / 2, 15, 0xFFFFFF);
    }

    @Override
    public void close() {
        ModConfig.save();
        client.setScreen(parent);
    }
}
