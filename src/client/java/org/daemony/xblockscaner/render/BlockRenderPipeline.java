package org.daemony.xblockscaner.render;

import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import org.daemony.xblockscaner.config.ModConfig;
import org.daemony.xblockscaner.scan.BlockScanner;

/**
 * 在世界中穿墙渲染扫描结果。
 * <ul>
 *   <li>反矿透真残骸 → 蓝色填充框</li>
 *   <li>残骸掉落物 → 绿色填充框</li>
 * </ul>
 */
public class BlockRenderPipeline {
    private static final GizmoStyle ANTI_XRAY_STYLE = GizmoStyle.fill(0xB24D80FF);
    private static final GizmoStyle DEBRIS_ITEM_STYLE = GizmoStyle.fill(0xB233FF4D);
    private static final double CULL_DISTANCE_SQ =
            BlockScanner.CULL_DISTANCE * BlockScanner.CULL_DISTANCE;

    public void init() {
        LevelRenderEvents.BEFORE_GIZMOS.register(this::render);
    }

    private void render(LevelSubmitContext context) {
        if (!ModConfig.blockScanner()) return;
        if (!BlockScanner.getInstance().isEnabled()) return;

        Vec3 camera = context.levelState().cameraRenderState.pos;

        // 方块校验由 100ms 可见列表缓存完成；这里再做逐帧精确距离裁剪
        for (BlockPos pos : BlockScanner.getInstance().getVisibleBlocks(camera)) {
            if (pos.distToCenterSqr(camera) > CULL_DISTANCE_SQ) continue;
            Gizmos.cuboid(box(pos), ANTI_XRAY_STYLE).setAlwaysOnTop();
        }

        for (BlockPos pos : BlockScanner.getInstance().getDebrisItems(Minecraft.getInstance())) {
            if (pos.distToCenterSqr(camera) > CULL_DISTANCE_SQ) continue;
            Gizmos.cuboid(box(pos), DEBRIS_ITEM_STYLE).setAlwaysOnTop();
        }
    }

    private static AABB box(BlockPos pos) {
        return new AABB(pos.getX(), pos.getY(), pos.getZ(),
                pos.getX() + 1, pos.getY() + 1, pos.getZ() + 1);
    }
}
