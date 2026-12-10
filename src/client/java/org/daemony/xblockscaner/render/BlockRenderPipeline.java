package org.daemony.xblockscaner.render;

import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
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

    private void render(LevelRenderContext context) {
        if (!ModConfig.blockScanner()) return;
        if (!BlockScanner.getInstance().isEnabled()) return;
        Level world = Minecraft.getInstance().level;
        if (world == null) return;

        Vec3 camera = context.levelState().cameraRenderState.pos;

        // 距离裁剪 + 方块校验：防止已挖除/失效坐标渲染幻影框，并控制 gizmo 数量
        for (BlockPos pos : BlockScanner.getInstance().getAntiXrayBlocks()) {
            if (pos.distToCenterSqr(camera) > CULL_DISTANCE_SQ) continue;
            if (!world.getBlockState(pos).is(Blocks.ANCIENT_DEBRIS)) continue;
            Gizmos.cuboid(box(pos), ANTI_XRAY_STYLE).setAlwaysOnTop();
        }

        for (BlockPos pos : BlockScanner.getInstance().getDebrisItems(Minecraft.getInstance())) {
            Gizmos.cuboid(box(pos), DEBRIS_ITEM_STYLE).setAlwaysOnTop();
        }
    }

    private static AABB box(BlockPos pos) {
        return new AABB(pos.getX(), pos.getY(), pos.getZ(),
                pos.getX() + 1, pos.getY() + 1, pos.getZ() + 1);
    }
}
