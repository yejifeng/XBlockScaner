package org.daemony.xblockscaner.scan;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.google.gson.Gson;

import net.fabricmc.loader.api.FabricLoader;

import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.Items;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.WorldChunk;

import org.daemony.xblockscaner.config.ModConfig;

/**
 * 区块扫描器：反矿透真残骸扫描 + 残骸掉落物跟踪。
 */
public class BlockScanner {
    private static final BlockScanner INSTANCE = new BlockScanner();
    private static final long SCAN_COOLDOWN_MS = 2000;
    private static final Path SAVE_FILE = FabricLoader.getInstance()
            .getGameDir().resolve("xblockscaner_scanner.json");
    private static final Path SAVE_TMP = SAVE_FILE.resolveSibling("xblockscaner_scanner.json.tmp");
    /** 存档条目上限，超出时按距玩家距离淘汰最远条目，防止无限增长 */
    private static final int MAX_SAVED_BLOCKS = 20000;
    private static final Gson GSON = new Gson();

    private volatile boolean enabled = false;
    private final Set<BlockPos> antiXrayBlocks = new HashSet<>();
    // 快照缓存：变异点置脏，查询时按需重建，避免每帧全量复制
    private List<BlockPos> blocksSnapshot = Collections.emptyList();
    private boolean blocksDirty = true;
    // 掉落物查询 100ms 缓存，HUD 与渲染共用
    private List<BlockPos> debrisCache = Collections.emptyList();
    private long debrisCacheTime;
    private int lastCenterChunkX = Integer.MAX_VALUE;
    private int lastCenterChunkZ = Integer.MAX_VALUE;
    private long lastScanTime;
    private World lastWorld;

    // 分帧扫描
    private int scanCursorX, scanCursorZ;
    private boolean scanInProgress;

    private BlockScanner() {}

    public static BlockScanner getInstance() { return INSTANCE; }

    public boolean isEnabled() { return enabled; }

    public void toggle(MinecraftClient client) {
        enabled = !enabled;
        if (enabled) {
            loadPositions();
            lastCenterChunkX = Integer.MAX_VALUE;
            lastCenterChunkZ = Integer.MAX_VALUE;
            lastScanTime = 0;
            if (client.player != null)
                client.player.sendMessage(Text.literal("§6[XBlockScaner] §aON"), true);
        } else {
            savePositions();
            antiXrayBlocks.clear();
            blocksDirty = true;
            if (client.player != null)
                client.player.sendMessage(Text.literal("§6[XBlockScaner] §cOFF"), true);
        }
    }

    public void clearAll(MinecraftClient client) {
        antiXrayBlocks.clear();
        blocksDirty = true;
        savePositions();
        lastCenterChunkX = Integer.MAX_VALUE;
        lastCenterChunkZ = Integer.MAX_VALUE;
        lastScanTime = 0;
        if (client.player != null)
            client.player.sendMessage(Text.literal("§6[XBlockScaner] §c已重新扫描"), true);
    }

    // ==================== 持久化 ====================

    private void savePositions() {
        try {
            List<int[]> a = new ArrayList<>();
            for (BlockPos pos : antiXrayBlocks)
                a.add(new int[]{pos.getX(), pos.getY(), pos.getZ()});
            SaveData data = new SaveData();
            data.antiXrayBlocks = a;
            try (Writer w = Files.newBufferedWriter(SAVE_TMP)) {
                GSON.toJson(data, w);
            }
            // 原子替换，避免中断写入产生截断 JSON
            try {
                Files.move(SAVE_TMP, SAVE_FILE,
                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(SAVE_TMP, SAVE_FILE, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception e) {
            System.err.println("[XBlockScaner] 保存扫描结果失败: " + e.getMessage());
        }
    }

    private void loadPositions() {
        try {
            if (!Files.exists(SAVE_FILE)) return;
            SaveData data;
            try (Reader r = Files.newBufferedReader(SAVE_FILE)) {
                data = GSON.fromJson(r, SaveData.class);
            }
            if (data != null && data.antiXrayBlocks != null) {
                for (int[] arr : data.antiXrayBlocks)
                    antiXrayBlocks.add(new BlockPos(arr[0], arr[1], arr[2]));
            }
        } catch (Exception e) {
            System.err.println("[XBlockScaner] 读取扫描结果失败: " + e.getMessage());
        }
        blocksDirty = true;
    }

    // ==================== 查询 ====================

    public List<BlockPos> getAntiXrayBlocks() {
        if (!enabled) return Collections.emptyList();
        if (blocksDirty) {
            blocksSnapshot = new ArrayList<>(antiXrayBlocks);
            blocksDirty = false;
        }
        return blocksSnapshot;
    }

    public int getAntiXrayCount() {
        return enabled ? antiXrayBlocks.size() : 0;
    }

    public List<BlockPos> getDebrisItems(MinecraftClient client) {
        if (!enabled) return Collections.emptyList();
        long now = System.currentTimeMillis();
        if (now - debrisCacheTime < 100) return debrisCache;
        List<BlockPos> result = new ArrayList<>();
        World world = client.world;
        if (world == null || client.player == null) return result;
        int radius = ModConfig.scanRadiusChunks();
        Box box = new Box(
                client.player.getX() - radius * 16,
                world.getBottomY(),
                client.player.getZ() - radius * 16,
                client.player.getX() + radius * 16 + 16,
                world.getTopYInclusive(),
                client.player.getZ() + radius * 16 + 16);
        for (ItemEntity entity : world.getEntitiesByClass(ItemEntity.class, box,
                e -> e.getStack().isOf(Items.ANCIENT_DEBRIS)))
            result.add(entity.getBlockPos());
        debrisCache = result;
        debrisCacheTime = now;
        return result;
    }

    // ==================== 扫描 ====================

    public void scanIfNeeded(MinecraftClient client) {
        if (!enabled) return;
        World world = client.world;
        if (world == null) {
            if (lastWorld != null) { savePositions(); lastWorld = null; }
            return;
        }
        if (client.player == null) return;

        if (world != lastWorld) {
            lastWorld = world;
            loadPositions();
            lastCenterChunkX = Integer.MAX_VALUE;
            lastCenterChunkZ = Integer.MAX_VALUE;
            lastScanTime = 0;
        }

        BlockPos playerPos = client.player.getBlockPos();
        int chunkX = playerPos.getX() >> 4;
        int chunkZ = playerPos.getZ() >> 4;
        long now = System.currentTimeMillis();
        final int radius = ModConfig.scanRadiusChunks();
        final int minCX = chunkX - radius;
        final int maxCX = chunkX + radius;
        final int minCZ = chunkZ - radius;
        final int maxCZ = chunkZ + radius;

        if (chunkX != lastCenterChunkX || chunkZ != lastCenterChunkZ
                || (now - lastScanTime >= SCAN_COOLDOWN_MS && !scanInProgress)) {
            lastCenterChunkX = chunkX;
            lastCenterChunkZ = chunkZ;
            lastScanTime = now;
            scanCursorX = minCX;
            scanCursorZ = minCZ;
            scanInProgress = true;
        }

        if (!scanInProgress) return;
        final int CHUNKS_PER_TICK = 15;
        int scanned = 0;
        while (scanned < CHUNKS_PER_TICK && scanCursorX <= maxCX) {
            for (; scanCursorZ <= maxCZ && scanned < CHUNKS_PER_TICK; scanCursorZ++) {
                if (world.isChunkLoaded(scanCursorX, scanCursorZ)) {
                    scanAntiXray(world, scanCursorX, scanCursorZ, antiXrayBlocks);
                }
                scanned++;
            }
            if (scanCursorZ > maxCZ) { scanCursorZ = minCZ; scanCursorX++; }
        }

        if (scanCursorX > maxCX) {
            // 本轮完成，清理已消失/已挖掉的残骸
            antiXrayBlocks.removeIf(pos -> {
                if (!inChunkRange(pos, minCX, maxCX, minCZ, maxCZ)) return false;
                if (!world.isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) return false;
                var bs = world.getBlockState(pos);
                // 方块已不是残骸（被挖掉）→ 清除
                if (!bs.isOf(Blocks.ANCIENT_DEBRIS)) return true;
                // 是残骸但是假货 → 清除
                return !isRealDebris(world, pos);
            });
            pruneIfOversized(playerPos);
            blocksDirty = true;
            scanInProgress = false;
        }
    }

    /** 超出上限时按距玩家距离淘汰最远条目，防止存档无限增长 */
    private void pruneIfOversized(BlockPos center) {
        if (antiXrayBlocks.size() <= MAX_SAVED_BLOCKS) return;
        List<BlockPos> sorted = new ArrayList<>(antiXrayBlocks);
        sorted.sort(Comparator.comparingDouble(p -> p.getSquaredDistance(center)));
        antiXrayBlocks.clear();
        antiXrayBlocks.addAll(sorted.subList(0, MAX_SAVED_BLOCKS));
    }

    private static boolean inChunkRange(BlockPos pos, int minCX, int maxCX, int minCZ, int maxCZ) {
        int cx = pos.getX() >> 4, cz = pos.getZ() >> 4;
        return cx >= minCX && cx <= maxCX && cz >= minCZ && cz <= maxCZ;
    }

    /** 反矿透扫描：找所有残骸 → BFS判断真残骸 */
    private void scanAntiXray(World world, int chunkX, int chunkZ, Set<BlockPos> out) {
        WorldChunk chunk = world.getChunk(chunkX, chunkZ);
        ChunkSection[] sections = chunk.getSectionArray();
        BlockPos.Mutable mutable = new BlockPos.Mutable();
        for (int si = 0; si < sections.length; si++) {
            ChunkSection section = sections[si];
            if (section == null || section.isEmpty()) continue;
            if (!section.hasAny(s -> s.isOf(Blocks.ANCIENT_DEBRIS))) continue;
            int baseY = chunk.sectionIndexToCoord(si) * 16;
            for (int ly = 0; ly < 16; ly++) {
                int wy = baseY + ly;
                for (int lz = 0; lz < 16; lz++) {
                    for (int lx = 0; lx < 16; lx++) {
                        if (!section.getBlockState(lx, ly, lz).isOf(Blocks.ANCIENT_DEBRIS)) continue;
                        int wx = chunkX * 16 + lx;
                        int wz = chunkZ * 16 + lz;
                        mutable.set(wx, wy, wz);
                        if (isRealDebris(world, mutable)) {
                            out.add(new BlockPos(wx, wy, wz));
                            blocksDirty = true;
                        }
                    }
                }
            }
        }
    }

    /** 堡垒结构方块 */
    private static final Set<net.minecraft.block.Block> BASTION_BLOCKS = Set.of(
            Blocks.NETHER_BRICKS, Blocks.POLISHED_BLACKSTONE_BRICKS,
            Blocks.GLOWSTONE, Blocks.BONE_BLOCK);

    /** 判断残骸是否为真（非反矿透假货） */
    private boolean isRealDebris(World world, BlockPos pos) {
        for (Direction dir : Direction.values())
            if (world.getBlockState(pos.offset(dir)).isOf(Blocks.LAVA)) return true;

        for (Direction startDir : Direction.values()) {
            BlockPos start = pos.offset(startDir);
            if (!isAirInLoadedChunk(world, start)) continue;
            Set<BlockPos> visited = new HashSet<>();
            java.util.ArrayDeque<BlockPos> queue = new java.util.ArrayDeque<>();
            Set<net.minecraft.block.Block> touchedBastion = new HashSet<>();
            visited.add(pos);
            visited.add(start);
            queue.add(start);
            int airCount = 0;
            while (!queue.isEmpty()) {
                BlockPos cur = queue.poll();
                airCount++;
                if (airCount >= 23) return true;
                for (Direction dir : Direction.values()) {
                    BlockPos nb = cur.offset(dir);
                    if (!visited.add(nb)) continue;
                    var bs = world.getBlockState(nb);
                    if (bs.isOf(Blocks.LAVA)) return true;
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
    private static boolean isAirInLoadedChunk(World world, BlockPos pos) {
        if (pos.getY() < world.getBottomY() || pos.getY() > world.getTopYInclusive()) return false;
        int cx = pos.getX() >> 4, cz = pos.getZ() >> 4;
        if (!world.isChunkLoaded(cx, cz)) return false;
        WorldChunk chunk = world.getChunk(cx, cz);
        int sy = chunk.getSectionIndex(pos.getY());
        ChunkSection section = chunk.getSectionArray()[sy];
        // chunk 数据未就绪（空 section）→ 不当空气
        if (section == null || section.isEmpty()) return false;
        return world.getBlockState(pos).isAir();
    }

    // ==================== 持久化数据结构 ====================

    @SuppressWarnings("unused")
    private static class SaveData {
        List<int[]> antiXrayBlocks;
    }
}
