package org.daemony.xblockscaner.hud;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.phys.Vec3;
import org.daemony.xblockscaner.config.ModConfig;
import org.daemony.xblockscaner.scan.BlockScanner;

/**
 * 扫描 HUD：屏幕指定高度（默认 25%）处居中显示残骸方块与掉落物数量。
 */
public class ScanHud {
    public static void extractRenderState(GuiGraphicsExtractor extractor, DeltaTracker tickCounter) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || client.level == null) return;
        if (client.gui.hud.isHidden()) return;
        if (!ModConfig.blockScanner()) return;
        if (!BlockScanner.getInstance().isEnabled()) return;

        Vec3 camera = client.gameRenderer.mainCamera().position();
        int blocks = BlockScanner.getInstance().getAntiXrayCountNear(
                camera.x, camera.y, camera.z,
                BlockScanner.CULL_DISTANCE * BlockScanner.CULL_DISTANCE);
        int items = BlockScanner.getInstance().getDebrisItems(client).size();

        String blocksText = "远古残骸" + blocks + "个";
        String separator = " | ";
        String itemsText = "残骸掉落物" + items + "个";
        int totalWidth = client.font.width(blocksText + separator + itemsText);
        int scaledWidth = client.getWindow().getGuiScaledWidth();
        int scaledHeight = client.getWindow().getGuiScaledHeight();
        int x = (scaledWidth - totalWidth) / 2;
        int y = (int) (scaledHeight * ModConfig.hudHeightPercent() / 100f);
        // 预留底部快捷栏（22px）、文字高度与边距，避免 HUD 叠在快捷栏上
        int maxY = scaledHeight - 22 - client.font.lineHeight - 2;
        y = Math.max(0, Math.min(y, maxY));

        x += drawText(extractor, client, blocksText, 0xFFFFFFFF, x, y);
        x += drawText(extractor, client, separator, 0xFFAAAAAA, x, y);
        drawText(extractor, client, itemsText, 0xFF55FF55, x, y);
    }

    private static int drawText(GuiGraphicsExtractor extractor, Minecraft client,
            String text, int color, int x, int y) {
        extractor.text(client.font, text, x, y, color, true);
        return client.font.width(text);
    }
}
