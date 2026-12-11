package org.daemony.xblockscaner;

import com.mojang.blaze3d.platform.InputConstants;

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

            boolean toggleDown = InputConstants.isKeyDown(ModConfig.toggleKeyCode());
            boolean clearDown = InputConstants.isKeyDown(ModConfig.clearKeyCode());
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
                boolean ctrl = InputConstants.isKeyDown(InputConstants.KEY_LCONTROL)
                        || InputConstants.isKeyDown(InputConstants.KEY_RCONTROL);
                boolean alt = InputConstants.isKeyDown(InputConstants.KEY_LALT)
                        || InputConstants.isKeyDown(InputConstants.KEY_RALT);
                boolean shift = InputConstants.isKeyDown(InputConstants.KEY_LSHIFT)
                        || InputConstants.isKeyDown(InputConstants.KEY_RSHIFT);
                // 捕获期不支持 Super，运行期同样屏蔽，避免 macOS ⌘+X 等系统组合误触
                boolean superDown = InputConstants.isKeyDown(InputConstants.KEY_LGUI)
                        || InputConstants.isKeyDown(InputConstants.KEY_RGUI);
                if (!superDown && togglePressed && ModConfig.matchesMods(ModConfig.toggleKeyMods(), ctrl, alt, shift)) {
                    BlockScanner.getInstance().toggle(client);
                } else if (!superDown && clearPressed && BlockScanner.getInstance().isEnabled()
                        && ModConfig.matchesMods(ModConfig.clearKeyMods(), ctrl, alt, shift)) {
                    BlockScanner.getInstance().clearAll(client);
                }
            }

            if (BlockScanner.getInstance().isEnabled() && !screenOpen) {
                BlockScanner.getInstance().scanIfNeeded(client);
            }
        });
    }
}
