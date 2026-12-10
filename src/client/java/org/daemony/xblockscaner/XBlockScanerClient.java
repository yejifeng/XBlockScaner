package org.daemony.xblockscaner;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.util.Identifier;

import org.lwjgl.glfw.GLFW;

import org.daemony.xblockscaner.config.ModConfig;
import org.daemony.xblockscaner.hud.ScanHud;
import org.daemony.xblockscaner.render.BlockRenderPipeline;
import org.daemony.xblockscaner.scan.BlockScanner;

public class XBlockScanerClient implements ClientModInitializer {
    private static boolean prevToggleDown;
    private static boolean prevClearDown;

    @Override
    public void onInitializeClient() {
        // 穿墙高亮渲染
        new BlockRenderPipeline().init();

        // 扫描计数 HUD
        HudElementRegistry.addLast(Identifier.of("xblockscaner", "scan_hud"), ScanHud::render);

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            // 与开关状态无关：断开世界时释放世界引用
            BlockScanner.getInstance().releaseWorld();

            long handle = client.getWindow().getHandle();
            boolean toggleDown = GLFW.glfwGetKey(handle, ModConfig.toggleKeyCode()) == GLFW.GLFW_PRESS;
            boolean clearDown = GLFW.glfwGetKey(handle, ModConfig.clearKeyCode()) == GLFW.GLFW_PRESS;
            boolean togglePressed = toggleDown && !prevToggleDown;
            boolean clearPressed = clearDown && !prevClearDown;
            prevToggleDown = toggleDown;
            prevClearDown = clearDown;

            // 总开关关闭：按键边沿照常消费，但不响应、不扫描
            if (!ModConfig.blockScanner()) return;

            // 屏幕打开时（如聊天输入）只消费边沿、不触发功能
            if (client.currentScreen == null) {
                boolean ctrl = GLFW.glfwGetKey(handle, GLFW.GLFW_KEY_LEFT_CONTROL) == GLFW.GLFW_PRESS
                        || GLFW.glfwGetKey(handle, GLFW.GLFW_KEY_RIGHT_CONTROL) == GLFW.GLFW_PRESS;
                boolean alt = GLFW.glfwGetKey(handle, GLFW.GLFW_KEY_LEFT_ALT) == GLFW.GLFW_PRESS
                        || GLFW.glfwGetKey(handle, GLFW.GLFW_KEY_RIGHT_ALT) == GLFW.GLFW_PRESS;
                boolean shift = GLFW.glfwGetKey(handle, GLFW.GLFW_KEY_LEFT_SHIFT) == GLFW.GLFW_PRESS
                        || GLFW.glfwGetKey(handle, GLFW.GLFW_KEY_RIGHT_SHIFT) == GLFW.GLFW_PRESS;
                if (togglePressed && ModConfig.matchesMods(ModConfig.toggleKeyMods(), ctrl, alt, shift)) {
                    BlockScanner.getInstance().toggle(client);
                } else if (clearPressed && ModConfig.matchesMods(ModConfig.clearKeyMods(), ctrl, alt, shift)) {
                    BlockScanner.getInstance().clearAll(client);
                }
            }

            if (BlockScanner.getInstance().isEnabled()) {
                BlockScanner.getInstance().scanIfNeeded(client);
            }
        });
    }
}
