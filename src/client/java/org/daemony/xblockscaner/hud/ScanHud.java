package org.daemony.xblockscaner.hud;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;

import org.daemony.xblockscaner.config.ModConfig;
import org.daemony.xblockscaner.scan.BlockScanner;

/**
 * 扫描 HUD：屏幕指定高度（默认 25%）处居中显示残骸方块与掉落物数量。
 */
public class ScanHud {
    public static void render(DrawContext drawContext, RenderTickCounter tickCounter) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.world == null) return;
        if (client.options.hudHidden) return;
        if (!ModConfig.blockScanner()) return;
        if (!BlockScanner.getInstance().isEnabled()) return;

        int blocks = BlockScanner.getInstance().getAntiXrayCountNear(
                client.player.getX(), client.player.getY(), client.player.getZ(),
                BlockScanner.CULL_DISTANCE * BlockScanner.CULL_DISTANCE);
        int items = BlockScanner.getInstance().getDebrisItems(client).size();

        String blocksText = "远古残骸" + blocks + "个";
        String separator = " | ";
        String itemsText = "残骸掉落物" + items + "个";
        int totalWidth = client.textRenderer.getWidth(blocksText + separator + itemsText);
        int scaledWidth = client.getWindow().getScaledWidth();
        int scaledHeight = client.getWindow().getScaledHeight();
        int x = (scaledWidth - totalWidth) / 2;
        int y = (int) (scaledHeight * ModConfig.hudHeightPercent() / 100f);
        // 预留底部快捷栏（22px）、文字高度与边距，避免 HUD 叠在快捷栏上
        int maxY = scaledHeight - 22 - client.textRenderer.fontHeight - 2;
        y = Math.max(0, Math.min(y, maxY));

        x += drawText(drawContext, client, blocksText, 0xFFFFFFFF, x, y);
        x += drawText(drawContext, client, separator, 0xFFAAAAAA, x, y);
        drawText(drawContext, client, itemsText, 0xFF55FF55, x, y);
    }

    private static int drawText(DrawContext drawContext, MinecraftClient client,
            String text, int color, int x, int y) {
        drawContext.drawText(client.textRenderer, text, x, y, color, true);
        return client.textRenderer.getWidth(text);
    }
}
