package org.daemony.xblockscaner.config;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * 游戏内配置界面：残骸扫描总开关、扫描半径、HUD 显示高度、开关键与计数刷新键（支持组合键）。
 */
public class ModConfigScreen extends Screen {
    private static final int CAPTURE_TOGGLE = 1;
    private static final int CAPTURE_CLEAR = 2;

    private final Screen parent;
    private int listeningFor;
    private boolean captureConflict;
    private boolean captureUnsupported;
    private boolean captureInvalidKey;

    public ModConfigScreen(Screen parent) {
        super(Component.literal("XBlockScaner 配置"));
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
        addRenderableWidget(Button.builder(Component.literal("§7[ - ]"), btn -> {
            if (ModConfig.hudHeightPercent() > 5) {
                ModConfig.setHudHeightPercent(ModConfig.hudHeightPercent() - 1);
                rebuildWidgets();
            }
        }).bounds(cx - 120, y, 40, 20).build());
        addRenderableWidget(new HudHeightSlider(cx - 80, y, 160, 20));
        addRenderableWidget(Button.builder(Component.literal("§a[ + ]"), btn -> {
            if (ModConfig.hudHeightPercent() < 95) {
                ModConfig.setHudHeightPercent(ModConfig.hudHeightPercent() + 1);
                rebuildWidgets();
            }
        }).bounds(cx + 80, y, 40, 20).build());
        y += 24;

        addRenderableWidget(Button.builder(
                Component.literal("完成"),
                btn -> onClose()
        ).bounds(cx - 50, y, 100, 20).build());
    }

    private void addKeyButton(int cx, int y, int captureTarget, String label, int keyCode, int mods) {
        String text;
        if (listeningFor == captureTarget) {
            if (captureInvalidKey) {
                text = "§c该按键不受支持（Esc 取消）";
            } else if (captureUnsupported) {
                text = "§c仅支持 Ctrl/Alt/Shift（Esc 取消）";
            } else if (captureConflict) {
                text = "§c组合已被占用，请按其它组合（Esc 取消）";
            } else {
                text = "§e按下新按键组合...（Esc 取消）";
            }
        } else {
            text = label + ": §b" + bindingName(keyCode, mods);
        }
        addRenderableWidget(Button.builder(Component.literal(text), btn -> {
            listeningFor = captureTarget;
            captureConflict = false;
            captureUnsupported = false;
            captureInvalidKey = false;
            rebuildWidgets();
        }).bounds(cx - 120, y, 240, 20).build());
    }

    private static String keyName(int keyCode) {
        InputConstants.Key key = InputConstants.Type.KEYSYM.getOrCreate(keyCode);
        return key == null ? "未知" : key.getDisplayName().getString();
    }

    private static String bindingName(int keyCode, int mods) {
        StringBuilder sb = new StringBuilder();
        if ((mods & ModConfig.MOD_CTRL) != 0) sb.append("Ctrl+");
        if ((mods & ModConfig.MOD_ALT) != 0) sb.append("Alt+");
        if ((mods & ModConfig.MOD_SHIFT) != 0) sb.append("Shift+");
        return sb.append(keyName(keyCode)).toString();
    }

    /** 输入修饰键位 → ModConfig 修饰键位 */
    private static int modsOf(int glfwMods) {
        int mods = 0;
        if ((glfwMods & InputConstants.MOD_CONTROL) != 0) mods |= ModConfig.MOD_CTRL;
        if ((glfwMods & InputConstants.MOD_ALT) != 0) mods |= ModConfig.MOD_ALT;
        if ((glfwMods & InputConstants.MOD_SHIFT) != 0) mods |= ModConfig.MOD_SHIFT;
        return mods;
    }

    /** 纯修饰键按下时不计入绑定，等待主键 */
    private static boolean isModifierKey(int keyCode) {
        return keyCode == InputConstants.KEY_LCONTROL || keyCode == InputConstants.KEY_RCONTROL
                || keyCode == InputConstants.KEY_LALT || keyCode == InputConstants.KEY_RALT
                || keyCode == InputConstants.KEY_LSHIFT || keyCode == InputConstants.KEY_RSHIFT
                || keyCode == InputConstants.KEY_LSUPER || keyCode == InputConstants.KEY_RSUPER;
    }

    /** HUD 显示高度滑块：5%~95%，名称与百分值常显 */
    private static class HudHeightSlider extends AbstractSliderButton {
        HudHeightSlider(int x, int y, int width, int height) {
            super(x, y, width, height, Component.empty(), (ModConfig.hudHeightPercent() - 5) / 90.0);
        }

        private int currentPercent() {
            return 5 + (int) Math.round(value * 90);
        }

        @Override
        protected void updateMessage() {
            // SliderWidget 自带消息默认只在悬停/聚焦时绘制，这里改为自绘常显
            setMessage(Component.empty());
        }

        @Override
        protected void applyValue() {
            ModConfig.setHudHeightPercentNoSave(currentPercent());
        }

        @Override
        public void extractWidgetRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
            super.extractWidgetRenderState(context, mouseX, mouseY, delta);
            context.centeredText(Minecraft.getInstance().font,
                    Component.literal("HUD显示高度: " + currentPercent() + "%"),
                    getX() + getWidth() / 2, getY() + (getHeight() - 8) / 2, 0xFFFFFFFF);
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
        // 点击任意控件（含捕获按钮本身）先结束按键监听；捕获按钮随后会重新进入监听
        listeningFor = 0;
        captureConflict = false;
        captureUnsupported = false;
        captureInvalidKey = false;
        return super.mouseClicked(click, doubled);
    }

    @Override
    public boolean keyPressed(KeyEvent input) {
        if (listeningFor != 0) {
            int code = input.key();
            if (code == InputConstants.KEY_ESCAPE) {
                listeningFor = 0;
                captureConflict = false;
                captureUnsupported = false;
                captureInvalidKey = false;
                rebuildWidgets();
                return true;
            }
            if (isModifierKey(code)) return true;
            // 仅支持 Ctrl/Alt/Shift，Super 组合提示并保持监听
            if ((input.modifiers() & InputConstants.MOD_SUPER) != 0) {
                captureUnsupported = true;
                captureInvalidKey = false;
                rebuildWidgets();
                return true;
            }
            // GLFW_KEY_UNKNOWN 等超出合法范围的键码无法通过 key sym 轮询，拒绝绑定
            if (!ModConfig.isValidKeyCode(code)) {
                captureInvalidKey = true;
                captureUnsupported = false;
                rebuildWidgets();
                return true;
            }
            captureUnsupported = false;
            captureInvalidKey = false;
            int mods = modsOf(input.modifiers());
            // 与另一功能完全相同的「键 + 修饰键」组合不可用：忽略输入并保持监听
            boolean conflicts = listeningFor == CAPTURE_TOGGLE
                    ? code == ModConfig.clearKeyCode() && mods == ModConfig.clearKeyMods()
                    : code == ModConfig.toggleKeyCode() && mods == ModConfig.toggleKeyMods();
            if (conflicts) {
                captureConflict = true;
                rebuildWidgets();
                return true;
            }
            if (listeningFor == CAPTURE_TOGGLE) {
                ModConfig.setToggleBinding(code, mods);
            } else {
                ModConfig.setClearBinding(code, mods);
            }
            listeningFor = 0;
            captureConflict = false;
            captureUnsupported = false;
            captureInvalidKey = false;
            rebuildWidgets();
            return true;
        }
        return super.keyPressed(input);
    }

    private void addToggle(int cx, int y, String label, boolean current,
                           java.util.function.Consumer<Boolean> setter) {
        addRenderableWidget(Button.builder(
                Component.literal((current ? "§a[✓] " : "§c[✗] ") + label),
                btn -> {
                    setter.accept(!current);
                    rebuildWidgets();
                }
        ).bounds(cx - 120, y, 240, 20).build());
    }

    private void addSpinner(int cx, int y, String name, int value,
                            java.util.function.Consumer<Integer> setter,
                            int min, int max, String unit) {
        addRenderableWidget(Button.builder(Component.literal("§7[ - ]"),
                btn -> { if (value > min) { setter.accept(value - 1); rebuildWidgets(); } }
        ).bounds(cx - 90, y, 40, 20).build());
        addRenderableWidget(Button.builder(Component.literal(name + ": " + value + unit), btn -> {}
        ).bounds(cx - 50, y, 100, 20).build());
        addRenderableWidget(Button.builder(Component.literal("§a[ + ]"),
                btn -> { if (value < max) { setter.accept(value + 1); rebuildWidgets(); } }
        ).bounds(cx + 50, y, 40, 20).build());
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
        context.fill(0, 0, width, height, 0x80000000);
        super.extractRenderState(context, mouseX, mouseY, delta);
        context.centeredText(font, Component.literal("XBlockScaner 配置"),
                width / 2, 15, 0xFFFFFF);
    }

    @Override
    public void onClose() {
        ModConfig.save();
        minecraft.gui.setScreen(parent);
    }
}
