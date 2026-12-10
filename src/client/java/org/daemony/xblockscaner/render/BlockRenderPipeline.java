package org.daemony.xblockscaner.render;

import java.util.List;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.system.MemoryUtil;

import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.MappableRingBuffer;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.BuiltBuffer;
import net.minecraft.client.util.BufferAllocator;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;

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
    private static final String MOD_ID = "xblockscaner";
    private static BlockRenderPipeline instance;

    private static final RenderPipeline FILLED_THROUGH_WALLS = RenderPipelines.register(
            RenderPipeline.builder(RenderPipelines.POSITION_COLOR_SNIPPET)
                    .withLocation(Identifier.of(MOD_ID, "pipeline/scanner_filled_box"))
                    .withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
                    .build()
    );

    private static final BufferAllocator allocator = new BufferAllocator(131072);
    private BufferBuilder buffer;

    private static final Vector4f COLOR_MODULATOR = new Vector4f(1f, 1f, 1f, 1f);
    private static final Vector3f MODEL_OFFSET = new Vector3f();
    private static final Matrix4f TEXTURE_MATRIX = new Matrix4f();
    private MappableRingBuffer vertexBuffer;

    public static BlockRenderPipeline getInstance() {
        return instance;
    }

    public void init() {
        instance = this;
        WorldRenderEvents.BEFORE_TRANSLUCENT.register(this::render);
    }

    private static long lastErrorLogMs;

    private void render(WorldRenderContext context) {
        try {
            if (extract(context)) {
                drawFilledThroughWalls(FILLED_THROUGH_WALLS);
            }
        } catch (Exception e) {
            long now = System.currentTimeMillis();
            if (now - lastErrorLogMs > 5000) {
                lastErrorLogMs = now;
                System.err.println("[XBlockScaner] Render error: " + e.getMessage());
            }
            // 尽力结算未完成的构建器并归还 allocator 内存（已 end 过的会抛异常，忽略）
            if (buffer != null) {
                try { buffer.end().close(); } catch (Exception ignored) {}
                buffer = null;
            }
        }
    }

    private boolean extract(WorldRenderContext context) {
        if (!ModConfig.blockScanner()) return false;
        if (!BlockScanner.getInstance().isEnabled()) return false;

        MatrixStack matrices = context.matrices();
        Vec3d camera = context.worldState().cameraRenderState.pos;

        matrices.push();
        try {
            matrices.translate(-camera.x, -camera.y, -camera.z);

            if (buffer == null) {
                buffer = new BufferBuilder(allocator,
                        FILLED_THROUGH_WALLS.getVertexFormatMode(),
                        FILLED_THROUGH_WALLS.getVertexFormat());
            }

            Matrix4fc positionMatrix = matrices.peek().getPositionMatrix();
            boolean drew = false;

            // ── 反矿透真残骸 → 蓝色填充框 ──
            List<BlockPos> antiXray = BlockScanner.getInstance().getAntiXrayBlocks();
            World world = MinecraftClient.getInstance().world;
            double maxDistSq = BlockScanner.CULL_DISTANCE * BlockScanner.CULL_DISTANCE;
            for (BlockPos ap : antiXray) {
                // 距离裁剪 + 方块校验：防止已挖除/失效坐标渲染幻影框，并控制顶点开销
                if (ap.getSquaredDistance(camera) > maxDistSq) continue;
                if (world == null || !world.getBlockState(ap).isOf(Blocks.ANCIENT_DEBRIS)) continue;
                renderFilledBox(positionMatrix, buffer,
                        ap.getX(), ap.getY(), ap.getZ(), ap.getX()+1, ap.getY()+1, ap.getZ()+1,
                        0.3f, 0.5f, 1f, 0.7f);
                drew = true;
            }

            // ── 残骸掉落物 → 绿色填充框 ──
            List<BlockPos> debrisItems =
                    BlockScanner.getInstance().getDebrisItems(MinecraftClient.getInstance());
            for (BlockPos ip : debrisItems) {
                renderFilledBox(positionMatrix, buffer,
                        ip.getX(), ip.getY(), ip.getZ(), ip.getX()+1, ip.getY()+1, ip.getZ()+1,
                        0.2f, 1f, 0.3f, 0.7f);
                drew = true;
            }

            return drew;
        } finally {
            matrices.pop();
        }
    }

    private void renderFilledBox(Matrix4fc positionMatrix, BufferBuilder buffer,
            float minX, float minY, float minZ,
            float maxX, float maxY, float maxZ,
            float red, float green, float blue, float alpha) {
        buffer.vertex(positionMatrix, minX, minY, maxZ).color(red, green, blue, alpha);
        buffer.vertex(positionMatrix, maxX, minY, maxZ).color(red, green, blue, alpha);
        buffer.vertex(positionMatrix, maxX, maxY, maxZ).color(red, green, blue, alpha);
        buffer.vertex(positionMatrix, minX, maxY, maxZ).color(red, green, blue, alpha);
        buffer.vertex(positionMatrix, maxX, minY, minZ).color(red, green, blue, alpha);
        buffer.vertex(positionMatrix, minX, minY, minZ).color(red, green, blue, alpha);
        buffer.vertex(positionMatrix, minX, maxY, minZ).color(red, green, blue, alpha);
        buffer.vertex(positionMatrix, maxX, maxY, minZ).color(red, green, blue, alpha);
        buffer.vertex(positionMatrix, minX, minY, minZ).color(red, green, blue, alpha);
        buffer.vertex(positionMatrix, minX, minY, maxZ).color(red, green, blue, alpha);
        buffer.vertex(positionMatrix, minX, maxY, maxZ).color(red, green, blue, alpha);
        buffer.vertex(positionMatrix, minX, maxY, minZ).color(red, green, blue, alpha);
        buffer.vertex(positionMatrix, maxX, minY, maxZ).color(red, green, blue, alpha);
        buffer.vertex(positionMatrix, maxX, minY, minZ).color(red, green, blue, alpha);
        buffer.vertex(positionMatrix, maxX, maxY, minZ).color(red, green, blue, alpha);
        buffer.vertex(positionMatrix, maxX, maxY, maxZ).color(red, green, blue, alpha);
        buffer.vertex(positionMatrix, minX, maxY, maxZ).color(red, green, blue, alpha);
        buffer.vertex(positionMatrix, maxX, maxY, maxZ).color(red, green, blue, alpha);
        buffer.vertex(positionMatrix, maxX, maxY, minZ).color(red, green, blue, alpha);
        buffer.vertex(positionMatrix, minX, maxY, minZ).color(red, green, blue, alpha);
        buffer.vertex(positionMatrix, minX, minY, minZ).color(red, green, blue, alpha);
        buffer.vertex(positionMatrix, maxX, minY, minZ).color(red, green, blue, alpha);
        buffer.vertex(positionMatrix, maxX, minY, maxZ).color(red, green, blue, alpha);
        buffer.vertex(positionMatrix, minX, minY, maxZ).color(red, green, blue, alpha);
    }

    private void drawFilledThroughWalls(RenderPipeline pipeline) {
        BuiltBuffer builtBuffer = buffer.end();
        try {
            BuiltBuffer.DrawParameters drawParameters = builtBuffer.getDrawParameters();
            VertexFormat format = drawParameters.format();

            GpuBuffer vertices = upload(drawParameters, format, builtBuffer);

            MinecraftClient client = MinecraftClient.getInstance();
            GpuBuffer indices;
            VertexFormat.IndexType indexType;

            builtBuffer.sortQuads(allocator,
                    RenderSystem.getProjectionType().getVertexSorter());
            indices = pipeline.getVertexFormat()
                    .uploadImmediateIndexBuffer(builtBuffer.getSortedBuffer());
            indexType = drawParameters.indexType();

            GpuBufferSlice dynamicTransforms = RenderSystem.getDynamicUniforms()
                    .write(RenderSystem.getModelViewMatrix(),
                            COLOR_MODULATOR, MODEL_OFFSET, TEXTURE_MATRIX);
            try (RenderPass renderPass = RenderSystem.getDevice()
                    .createCommandEncoder()
                    .createRenderPass(
                            () -> MOD_ID + " scanner render pass",
                            client.getFramebuffer().getColorAttachmentView(),
                            java.util.OptionalInt.empty(),
                            client.getFramebuffer().getDepthAttachmentView(),
                            java.util.OptionalDouble.empty())) {
                renderPass.setPipeline(pipeline);
                RenderSystem.bindDefaultUniforms(renderPass);
                renderPass.setUniform("DynamicTransforms", dynamicTransforms);
                renderPass.setVertexBuffer(0, vertices);
                renderPass.setIndexBuffer(indices, indexType);
                renderPass.drawIndexed(0, 0, drawParameters.indexCount(), 1);
            }

            buffer = null;
        } finally {
            // 成功或异常都推进环形缓冲，避免下一帧复用仍被 GPU 引用的切片
            if (vertexBuffer != null) vertexBuffer.rotate();
            builtBuffer.close();
        }
    }

    private GpuBuffer upload(BuiltBuffer.DrawParameters drawParameters,
            VertexFormat format, BuiltBuffer builtBuffer) {
        int vertexBufferSize = drawParameters.vertexCount() * format.getVertexSize();

        if (vertexBuffer == null || vertexBuffer.size() < vertexBufferSize) {
            if (vertexBuffer != null) {
                vertexBuffer.close();
            }
            vertexBuffer = new MappableRingBuffer(
                    () -> MOD_ID + " scanner render pipeline",
                    GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_MAP_WRITE,
                    vertexBufferSize);
        }

        CommandEncoder commandEncoder = RenderSystem.getDevice().createCommandEncoder();
        try (GpuBuffer.MappedView mappedView = commandEncoder.mapBuffer(
                vertexBuffer.getBlocking().slice(0, builtBuffer.getBuffer().remaining()),
                false, true)) {
            MemoryUtil.memCopy(builtBuffer.getBuffer(), mappedView.data());
        }

        return vertexBuffer.getBlocking();
    }

    public void close() {
        allocator.close();
        if (vertexBuffer != null) {
            vertexBuffer.close();
            vertexBuffer = null;
        }
    }
}
