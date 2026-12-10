package org.daemony.xblockscaner;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Window;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.resources.Identifier;

import org.daemony.xblockscaner.config.ModConfig;
import org.daemony.xblockscaner.hud.ScanHud;
import org.daemony.xblockscaner.render.BlockRenderPipeline;
import org.daemony.xblockscaner.scan.BlockScanner;

public class XBlockScanerClient implements ClientModInitializer {
    private static boolean prevToggleDown;
    private static boolean prevClearDown;
    private static boolean prevScreenOpen;

    @Override
    public void onInitializeClient() {
        // 穿墙高亮渲染
        new BlockRenderPipeline().init();

        // 扫描计数 HUD
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("xblockscaner", "scan_hud"), ScanHud::extractRenderState);

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            // 与开关状态无关：断开世界时释放世界引用
            BlockScanner.getInstance().releaseWorld();

            Window window = client.getWindow();
            boolean toggleDown = InputConstants.isKeyDown(window, ModConfig.toggleKeyCode());
            boolean clearDown = InputConstants.isKeyDown(window, ModConfig.clearKeyCode());
            boolean screenOpen = client.gui.screen() != null;
            // 界面开关瞬间同步边沿状态，避免用于关闭界面的按键穿透触发
            if (screenOpen != prevScreenOpen) {
                prevToggleDown = toggleDown;
                prevClearDown = clearDown;
                prevScreenOpen = screenOpen;
            }
            boolean togglePressed = toggleDown && !prevToggleDown;
            boolean clearPressed = clearDown && !prevClearDown;
            prevToggleDown = toggleDown;
            prevClearDown = clearDown;

            // 总开关关闭：按键边沿照常消费，但不响应、不扫描
            if (!ModConfig.blockScanner()) return;

            // 屏幕打开时（如聊天输入）只消费边沿、不触发功能
            if (!screenOpen) {
                boolean ctrl = InputConstants.isKeyDown(window, InputConstants.KEY_LCONTROL)
                        || InputConstants.isKeyDown(window, InputConstants.KEY_RCONTROL);
                boolean alt = InputConstants.isKeyDown(window, InputConstants.KEY_LALT)
                        || InputConstants.isKeyDown(window, InputConstants.KEY_RALT);
                boolean shift = InputConstants.isKeyDown(window, InputConstants.KEY_LSHIFT)
                        || InputConstants.isKeyDown(window, InputConstants.KEY_RSHIFT);
                if (togglePressed && ModConfig.matchesMods(ModConfig.toggleKeyMods(), ctrl, alt, shift)) {
                    BlockScanner.getInstance().toggle(client);
                } else if (clearPressed && ModConfig.matchesMods(ModConfig.clearKeyMods(), ctrl, alt, shift)) {
                    BlockScanner.getInstance().clearAll(client);
                }
            }

            if (BlockScanner.getInstance().isEnabled() && !screenOpen) {
                BlockScanner.getInstance().scanIfNeeded(client);
            }
        });
    }
}
