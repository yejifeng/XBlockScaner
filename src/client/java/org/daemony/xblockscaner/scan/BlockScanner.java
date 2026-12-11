package org.daemony.xblockscaner.scan;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.daemony.xblockscaner.config.ModConfig;

/**
 * 区块扫描器：反矿透真残骸扫描 + 残骸掉落物跟踪。
 */
public class BlockScanner {
    private static final BlockScanner INSTANCE = new BlockScanner();
    private static final long SCAN_COOLDOWN_MS = 2000;
    /** 渲染与 HUD 计数共用的距离裁剪半径（格） */
    public static final double CULL_DISTANCE = 256.0;
    /** 会话内条目上限，超出时按距玩家距离淘汰最远条目，防止长时间跑图无限增长 */
    private static final int MAX_SAVED_BLOCKS = 20000;
    /** 清理阶段真伪复判的分帧预算（条/ tick） */
    private static final int CLEANUP_RECHECK_PER_TICK = 16;

    private volatile boolean enabled = false;
    private final Set<BlockPos> antiXrayBlocks = new HashSet<>();
    // 快照缓存：变异点置脏，查询时按需重建，避免每帧全量复制
    private List<BlockPos> blocksSnapshot = Collections.emptyList();
    private boolean blocksDirty = true;
    // 掉落物查询 100ms 缓存，HUD 与渲染共用
    private List<BlockPos> debrisCache = Collections.emptyList();
    private long debrisCacheTime;
    // HUD 计数 100ms 缓存（唯一调用方 ScanHud 使用固定裁剪半径）
    private int nearCountCache;
    private long nearCountCacheTime;
    // 渲染可见列表 100ms 缓存：距相机 ≤CULL_DISTANCE 且方块校验通过，与 HUD 缓存同口径
    private List<BlockPos> visibleCache = Collections.emptyList();
    private long visibleCacheTime;
    private int lastCenterChunkX = Integer.MAX_VALUE;
    private int lastCenterChunkZ = Integer.MAX_VALUE;
    private long lastScanTime;
    private long lastPruneTime;
    private Level lastWorld;
    private int lastRadius = -1;
    // 本轮已扫描的 chunk（一轮跨多 tick，须为字段）：完成清理时跳过其复判，避免重复 BFS
    private final Set<Long> scannedChunks = new HashSet<>();

    // 分帧扫描
    private int scanCursorX, scanCursorZ;
    private boolean scanInProgress;
    // 清理真伪复判队列：方块存在性即时清理，真伪分帧复判
    private final ArrayDeque<BlockPos> cleanupQueue = new ArrayDeque<>();
    private final Set<BlockPos> cleanupPending = new HashSet<>();

    private static final Direction[] DIRECTIONS = Direction.values();

    private BlockScanner() {}

    public static BlockScanner getInstance() { return INSTANCE; }

    public boolean isEnabled() { return enabled; }

    public void toggle(Minecraft client) {
        enabled = !enabled;
        nearCountCacheTime = 0;
        if (enabled) {
            lastCenterChunkX = Integer.MAX_VALUE;
            lastCenterChunkZ = Integer.MAX_VALUE;
            lastScanTime = 0;
            if (client.player != null)
                client.player.sendOverlayMessage(Component.literal("§6[XBlockScaner] §aON"));
        } else {
            antiXrayBlocks.clear();
            clearCleanupState();
            scannedChunks.clear();
            blocksSnapshot = Collections.emptyList();
            blocksDirty = true;
            visibleCacheTime = 0;
            scanInProgress = false;
            if (client.player != null)
                client.player.sendOverlayMessage(Component.literal("§6[XBlockScaner] §cOFF"));
        }
    }

    public void clearAll(Minecraft client) {
        antiXrayBlocks.clear();
        clearCleanupState();
        scannedChunks.clear();
        blocksDirty = true;
        nearCountCacheTime = 0;
        visibleCacheTime = 0;
        lastCenterChunkX = Integer.MAX_VALUE;
        lastCenterChunkZ = Integer.MAX_VALUE;
        lastScanTime = 0;
        if (client.player != null)
            client.player.sendOverlayMessage(Component.translatable("xblockscaner.message.cleared"));
    }

    private void clearCleanupState() {
        cleanupQueue.clear();
        cleanupPending.clear();
    }

    // ==================== 查询 ====================

    public List<BlockPos> getAntiXrayBlocks() {
        if (!enabled) return Collections.emptyList();
        if (blocksDirty) {
            blocksSnapshot = Collections.unmodifiableList(new ArrayList<>(antiXrayBlocks));
            blocksDirty = false;
        }
        return blocksSnapshot;
    }

    public int getAntiXrayCountNear(double x, double y, double z, double maxDistSq) {
        if (!enabled) return 0;
        long now = System.currentTimeMillis();
        if (now - nearCountCacheTime < 100) return nearCountCache;
        Level world = Minecraft.getInstance().level;
        if (world == null) return 0;
        int count = 0;
        for (BlockPos pos : antiXrayBlocks)
            if (pos.distToCenterSqr(x, y, z) <= maxDistSq
                    && world.getBlockState(pos).is(Blocks.ANCIENT_DEBRIS)) count++;
        nearCountCache = count;
        nearCountCacheTime = now;
        return count;
    }

    /** 渲染可见残骸：100ms 缓存复用校验结果，避免每帧对范围内条目逐条 getBlockState */
    public List<BlockPos> getVisibleBlocks(Vec3 camera) {
        if (!enabled) return Collections.emptyList();
        long now = System.currentTimeMillis();
        if (now - visibleCacheTime < 100) return visibleCache;
        Level world = Minecraft.getInstance().level;
        if (world == null) return Collections.emptyList();
        double cullSq = CULL_DISTANCE * CULL_DISTANCE;
        List<BlockPos> result = new ArrayList<>();
        for (BlockPos pos : getAntiXrayBlocks())
            if (pos.distToCenterSqr(camera) <= cullSq
                    && world.getBlockState(pos).is(Blocks.ANCIENT_DEBRIS)) result.add(pos);
        visibleCache = result;
        visibleCacheTime = now;
        return result;
    }

    public List<BlockPos> getDebrisItems(Minecraft client) {
        if (!enabled) return Collections.emptyList();
        long now = System.currentTimeMillis();
        if (now - debrisCacheTime < 100) return debrisCache;
        List<BlockPos> result = new ArrayList<>();
        Level world = client.level;
        if (world == null || client.player == null) return result;
        int radius = ModConfig.scanRadiusChunks();
        AABB box = new AABB(
                client.player.getX() - radius * 16,
                world.getMinY(),
                client.player.getZ() - radius * 16,
                client.player.getX() + radius * 16 + 16,
                world.getMaxY() + 1,
                client.player.getZ() + radius * 16 + 16);
        for (ItemEntity entity : world.getEntitiesOfClass(ItemEntity.class, box,
                e -> e.getItem().is(Items.ANCIENT_DEBRIS)))
            result.add(entity.blockPosition());
        debrisCache = result;
        debrisCacheTime = now;
        return result;
    }

    // ==================== 扫描 ====================

    /** 非激活状态（断连/关闭扫描/总开关关闭）下释放 ClientWorld 引用，防止内存泄漏 */
    public void releaseWorld() {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null || !enabled || !ModConfig.blockScanner()) lastWorld = null;
    }

    public void scanIfNeeded(Minecraft client) {
        Level world = client.level;
        if (world == null) {
            lastWorld = null;
            return;
        }
        if (!enabled) return;
        if (client.player == null) return;

        // 切换世界/维度：清空结果并从头重扫，避免跨维度坐标串扰
        if (world != lastWorld) {
            lastWorld = world;
            antiXrayBlocks.clear();
            clearCleanupState();
            scannedChunks.clear();
            blocksDirty = true;
            debrisCacheTime = 0;
            nearCountCacheTime = 0;
            visibleCacheTime = 0;
            scanInProgress = false;
            lastPruneTime = 0;
            lastCenterChunkX = Integer.MAX_VALUE;
            lastCenterChunkZ = Integer.MAX_VALUE;
            lastScanTime = 0;
        }

        recheckDebrisQueue(world);

        BlockPos playerPos = client.player.blockPosition();
        int chunkX = playerPos.getX() >> 4;
        int chunkZ = playerPos.getZ() >> 4;
        long now = System.currentTimeMillis();
        final int radius = ModConfig.scanRadiusChunks();
        // 半径变更：旧范围结果失效，清空重扫，避免残留坐标或新环带漏扫
        if (radius != lastRadius) {
            lastRadius = radius;
            antiXrayBlocks.clear();
            clearCleanupState();
            scannedChunks.clear();
            blocksDirty = true;
            debrisCacheTime = 0;
            nearCountCacheTime = 0;
            visibleCacheTime = 0;
            scanInProgress = false;
            lastCenterChunkX = Integer.MAX_VALUE;
            lastCenterChunkZ = Integer.MAX_VALUE;
            lastScanTime = 0;
        }
        final int minCX = chunkX - radius;
        final int maxCX = chunkX + radius;
        final int minCZ = chunkZ - radius;
        final int maxCZ = chunkZ + radius;

        // 进行中的轮次不被移动/冷却打断，保证能完成并进入清理阶段
        if ((chunkX != lastCenterChunkX || chunkZ != lastCenterChunkZ
                || now - lastScanTime >= SCAN_COOLDOWN_MS) && !scanInProgress) {
            lastCenterChunkX = chunkX;
            lastCenterChunkZ = chunkZ;
            lastScanTime = now;
            scanCursorX = minCX;
            scanCursorZ = minCZ;
            scanInProgress = true;
            scannedChunks.clear();
        }

        if (!scanInProgress) return;
        final int CHUNKS_PER_TICK = 15;
        int scanned = 0;
        while (scanned < CHUNKS_PER_TICK && scanCursorX <= maxCX) {
            for (; scanCursorZ <= maxCZ && scanned < CHUNKS_PER_TICK; scanCursorZ++) {
                if (world.hasChunk(scanCursorX, scanCursorZ)) {
                    scanAntiXray(world, scanCursorX, scanCursorZ, antiXrayBlocks);
                    scannedChunks.add(ChunkPos.pack(scanCursorX, scanCursorZ));
                }
                scanned++;
            }
            if (scanCursorZ > maxCZ) { scanCursorZ = minCZ; scanCursorX++; }
        }

        if (scanCursorX > maxCX) {
            // 本轮完成：立即清理方块已消失的条目，真伪复判入队分帧执行
            antiXrayBlocks.removeIf(pos -> {
                if (!inChunkRange(pos, minCX, maxCX, minCZ, maxCZ)) return false;
                int posCX = pos.getX() >> 4, posCZ = pos.getZ() >> 4;
                // 自身区块未加载时无法判断方块是否仍在，保守保留
                if (!world.hasChunk(posCX, posCZ)) return false;
                var bs = world.getBlockState(pos);
                // 方块已不是残骸（被挖掉）→ 清除
                if (!bs.is(Blocks.ANCIENT_DEBRIS)) return true;
                // BFS 最远约 23 格，需 ±2 区块全部加载才能可靠复判真伪
                if (!isRecheckAreaLoaded(world, posCX, posCZ)) return false;
                // 本轮扫描时已做过真伪 BFS 的 chunk 跳过；仅补判扫描时未加载的 chunk
                if (!scannedChunks.contains(ChunkPos.pack(posCX, posCZ))
                        && cleanupPending.add(pos)) cleanupQueue.add(pos);
                return false;
            });
            visibleCacheTime = 0;
            pruneIfOversized(playerPos);
            blocksDirty = true;
            scanInProgress = false;
        }
        // 持续移动时扫描轮可能永不完成，超限淘汰限频兜底，避免每 tick 全量排序
        if (antiXrayBlocks.size() > MAX_SAVED_BLOCKS && now - lastPruneTime >= 1000) {
            lastPruneTime = now;
            pruneIfOversized(playerPos);
        }
    }

    /** 分帧复判真伪，避免清理阶段集中 BFS 造成单 tick 卡顿 */
    private void recheckDebrisQueue(Level world) {
        for (int i = 0; i < CLEANUP_RECHECK_PER_TICK && !cleanupQueue.isEmpty(); i++) {
            BlockPos pos = cleanupQueue.poll();
            cleanupPending.remove(pos);
            if (!antiXrayBlocks.contains(pos)) continue;
            int posCX = pos.getX() >> 4, posCZ = pos.getZ() >> 4;
            if (!world.hasChunk(posCX, posCZ)) continue;
            if (!world.getBlockState(pos).is(Blocks.ANCIENT_DEBRIS)) {
                antiXrayBlocks.remove(pos);
                blocksDirty = true;
                visibleCacheTime = 0;
                continue;
            }
            if (!isRecheckAreaLoaded(world, posCX, posCZ)) continue; // 范围未全加载，留待下一轮重新入队
            if (!isRealDebris(world, pos)) {
                antiXrayBlocks.remove(pos);
                blocksDirty = true;
                visibleCacheTime = 0;
            }
        }
    }

    /** 超出上限时按距玩家距离淘汰最远条目，防止会话内无限增长 */
    private void pruneIfOversized(BlockPos center) {
        if (antiXrayBlocks.size() <= MAX_SAVED_BLOCKS) return;
        List<BlockPos> sorted = new ArrayList<>(antiXrayBlocks);
        sorted.sort(Comparator.comparingDouble(p -> p.distSqr(center)));
        antiXrayBlocks.clear();
        antiXrayBlocks.addAll(sorted.subList(0, MAX_SAVED_BLOCKS));
        blocksDirty = true;
        visibleCacheTime = 0;
    }

    private static boolean inChunkRange(BlockPos pos, int minCX, int maxCX, int minCZ, int maxCZ) {
        int cx = pos.getX() >> 4, cz = pos.getZ() >> 4;
        return cx >= minCX && cx <= maxCX && cz >= minCZ && cz <= maxCZ;
    }

    /** 真伪复判所需 ±2 区块是否全部加载（覆盖 BFS 最远约 23 格） */
    private static boolean isRecheckAreaLoaded(Level world, int cx, int cz) {
        for (int dx = -2; dx <= 2; dx++)
            for (int dz = -2; dz <= 2; dz++)
                if (!world.hasChunk(cx + dx, cz + dz)) return false;
        return true;
    }

    /** 反矿透扫描：找所有残骸 → BFS判断真残骸 */
    private void scanAntiXray(Level world, int chunkX, int chunkZ, Set<BlockPos> out) {
        LevelChunk chunk = world.getChunk(chunkX, chunkZ);
        LevelChunkSection[] sections = chunk.getSections();
        BlockPos.MutableBlockPos mutable = new BlockPos.MutableBlockPos();
        for (int si = 0; si < sections.length; si++) {
            LevelChunkSection section = sections[si];
            if (section == null || section.hasOnlyAir()) continue;
            if (!section.maybeHas(s -> s.is(Blocks.ANCIENT_DEBRIS))) continue;
            int baseY = chunk.getSectionYFromSectionIndex(si) * 16;
            for (int ly = 0; ly < 16; ly++) {
                int wy = baseY + ly;
                for (int lz = 0; lz < 16; lz++) {
                    for (int lx = 0; lx < 16; lx++) {
                        if (!section.getBlockState(lx, ly, lz).is(Blocks.ANCIENT_DEBRIS)) continue;
                        int wx = chunkX * 16 + lx;
                        int wz = chunkZ * 16 + lz;
                        mutable.set(wx, wy, wz);
                        if (isRealDebris(world, mutable)) {
                            out.add(new BlockPos(wx, wy, wz));
                            blocksDirty = true;
                        } else if (out.contains(mutable)
                                && isRecheckAreaLoaded(world, chunkX, chunkZ)) {
                            // 已记录条目复判为假（环境已变）：即时剔除，不依赖完成时二次 BFS
                            out.remove(mutable);
                            blocksDirty = true;
                            visibleCacheTime = 0;
                        }
                    }
                }
            }
        }
    }

    /** 堡垒结构方块 */
    private static final Set<net.minecraft.world.level.block.Block> BASTION_BLOCKS = Set.of(
            Blocks.NETHER_BRICKS, Blocks.POLISHED_BLACKSTONE_BRICKS,
            Blocks.GLOWSTONE, Blocks.BONE_BLOCK);

    /** 判断残骸是否为真（非反矿透假货） */
    private boolean isRealDebris(Level world, BlockPos pos) {
        for (Direction dir : DIRECTIONS)
            if (world.getBlockState(pos.relative(dir)).is(Blocks.LAVA)) return true;

        for (Direction startDir : DIRECTIONS) {
            BlockPos start = pos.relative(startDir);
            if (!isAirInLoadedChunk(world, start)) continue;
            Set<BlockPos> visited = new HashSet<>();
            java.util.ArrayDeque<BlockPos> queue = new java.util.ArrayDeque<>();
            Set<net.minecraft.world.level.block.Block> touchedBastion = new HashSet<>();
            visited.add(pos.immutable());
            visited.add(start);
            queue.add(start);
            int airCount = 0;
            while (!queue.isEmpty()) {
                BlockPos cur = queue.poll();
                airCount++;
                if (airCount >= 23) return true;
                for (Direction dir : DIRECTIONS) {
                    BlockPos nb = cur.relative(dir);
                    if (!visited.add(nb)) continue;
                    var bs = world.getBlockState(nb);
                    if (bs.is(Blocks.LAVA)) return true;
                    if (BASTION_BLOCKS.contains(bs.getBlock())) {
                        touchedBastion.add(bs.getBlock());
                        if (touchedBastion.size() >= 2) return false;
                    } else if (isAirInLoadedChunk(world, nb)) {
                        queue.add(nb);
                    }
                }
            }
        }
        return false;
    }

    /** 检查方块是否为空气，且所在 chunk 已加载且数据已就绪 */
    private static boolean isAirInLoadedChunk(Level world, BlockPos pos) {
        if (pos.getY() < world.getMinY() || pos.getY() > world.getMaxY()) return false;
        int cx = pos.getX() >> 4, cz = pos.getZ() >> 4;
        if (!world.hasChunk(cx, cz)) return false;
        LevelChunk chunk = world.getChunk(cx, cz);
        int sy = chunk.getSectionIndex(pos.getY());
        LevelChunkSection section = chunk.getSections()[sy];
        // 客户端已加载区块数据完整：空 section 即全空气；仅 null section 保守处理
        if (section == null) return false;
        return section.hasOnlyAir() || world.getBlockState(pos).isAir();
    }
}
