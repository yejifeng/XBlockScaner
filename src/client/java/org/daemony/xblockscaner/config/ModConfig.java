package org.daemony.xblockscaner.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import com.mojang.blaze3d.platform.InputConstants;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * 功能总开关与 HUD 配置（config/xblockscaner.json）。
 * 设为 false 则彻底关闭对应功能，不响应快捷键也不执行任何逻辑。
 */
public class ModConfig {
    // 修饰键位掩码
    public static final int MOD_CTRL = 1;
    public static final int MOD_ALT = 2;
    public static final int MOD_SHIFT = 4;

    private static final int CONFIG_VERSION = 2;
    /** GLFW 键盘键码上限（GLFW_KEY_LAST / KEY_MENU） */
    private static final int GLFW_KEY_LAST = 348;

    /** GLFW 键盘键码合法范围（GLFW_KEY_SPACE..GLFW_KEY_LAST） */
    public static boolean isValidKeyCode(int code) { return code >= 32 && code <= GLFW_KEY_LAST; }
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CONFIG_PATH = FabricLoader.getInstance()
            .getConfigDir().resolve("xblockscaner.json");

    private static ConfigData data = new ConfigData();

    static {
        load();
    }

    public static boolean blockScanner() { return data.blockScanner; }
    public static void setBlockScanner(boolean v) { data.blockScanner = v; save(); }

    public static int scanRadiusChunks() {
        return Math.max(1, Math.min(16, data.scanRadiusChunks));
    }
    public static void setScanRadiusChunks(int v) {
        data.scanRadiusChunks = Math.max(1, Math.min(16, v));
        save();
    }

    public static int hudHeightPercent() {
        return Math.max(5, Math.min(95, data.hudHeightPercent));
    }
    public static void setHudHeightPercent(int v) {
        data.hudHeightPercent = Math.max(5, Math.min(95, v));
        save();
    }

    /** 滑块拖动期间只更新内存，界面关闭时统一落盘 */
    static void setHudHeightPercentNoSave(int v) {
        data.hudHeightPercent = Math.max(5, Math.min(95, v));
    }

    public static int toggleKeyCode() { return data.toggleKeyCode; }
    public static int toggleKeyMods() { return data.toggleKeyMods; }
    public static void setToggleBinding(int keyCode, int mods) {
        data.toggleKeyCode = keyCode;
        data.toggleKeyMods = mods;
        save();
    }

    public static int clearKeyCode() { return data.clearKeyCode; }
    public static int clearKeyMods() { return data.clearKeyMods; }
    public static void setClearBinding(int keyCode, int mods) {
        data.clearKeyCode = keyCode;
        data.clearKeyMods = mods;
        save();
    }

    /** 修饰键是否与绑定完全一致（精确匹配，避免无修饰的键被 Ctrl/Alt/Shift 误触发） */
    public static boolean matchesMods(int mods, boolean ctrl, boolean alt, boolean shift) {
        return ((mods & MOD_CTRL) != 0) == ctrl
                && ((mods & MOD_ALT) != 0) == alt
                && ((mods & MOD_SHIFT) != 0) == shift;
    }

    public static void load() {
        try {
            if (!Files.exists(CONFIG_PATH)) {
                save();
                return;
            }
            String json = Files.readString(CONFIG_PATH, StandardCharsets.UTF_8);
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            ConfigData loaded = GSON.fromJson(root, ConfigData.class);
            if (loaded != null) {
                // Gson 对缺失字段取默认值，需显式识别无版本号的旧格式
                if (!root.has("configVersion") || root.get("configVersion").isJsonNull()) {
                    loaded.configVersion = 0;
                }
                if (!root.has("keyCodeType") || root.get("keyCodeType").isJsonNull()) {
                    // 旧配置无键码类型：26.3 的 v3 配置视为 sdl，其余视为 glfw
                    loaded.keyCodeType = loaded.configVersion > CONFIG_VERSION ? "sdl" : "glfw";
                }
                data = loaded;
            }
            int version = data.configVersion;
            boolean fromSdl = "sdl".equals(data.keyCodeType);
            boolean oldVersion = version < CONFIG_VERSION;
            if (fromSdl) {
                // 来自 26.3 的 SDL scancode 配置：备份后重置为 GLFW 默认
                try {
                    Files.copy(CONFIG_PATH, CONFIG_PATH.resolveSibling("xblockscaner.json.pre-262.bak"),
                            StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException ignored) {}
                data.toggleKeyCode = InputConstants.KEY_X;
                data.toggleKeyMods = 0;
                data.clearKeyCode = InputConstants.KEY_X;
                data.clearKeyMods = MOD_CTRL;
                data.configVersion = CONFIG_VERSION;
            } else if (oldVersion) {
                // 旧版（无版本号）清除键固定为 Ctrl+键：迁移时补回 Ctrl 修饰
                data.clearKeyMods = MOD_CTRL;
                data.configVersion = CONFIG_VERSION;
            }
            data.keyCodeType = "glfw";
            // 缺失或非法键码 → 回退默认值
            if (!isValidKeyCode(data.toggleKeyCode)) {
                data.toggleKeyCode = InputConstants.KEY_X;
            }
            if (!isValidKeyCode(data.clearKeyCode)) {
                data.clearKeyCode = InputConstants.KEY_X;
            }
            if (data.hudHeightPercent <= 0) data.hudHeightPercent = 25;
            // 两功能绑定完全相同（手改/旧配置）时翻转计数刷新键的 Ctrl 位，保证其可达
            if (data.toggleKeyCode == data.clearKeyCode
                    && data.toggleKeyMods == data.clearKeyMods) {
                data.clearKeyMods ^= MOD_CTRL;
            }
            if (fromSdl || oldVersion) save();
        } catch (Exception e) {
            System.err.println("[XBlockScaner] 配置读取失败，重置默认: " + e.getMessage());
            // 先备份原文件，避免暂时性 IO 错误导致可恢复配置被覆盖
            try {
                Files.move(CONFIG_PATH, CONFIG_PATH.resolveSibling("xblockscaner.json.bak"),
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ignored) {}
            data = new ConfigData();
            save();
        }
    }

    public static void save() {
        Path tmp = CONFIG_PATH.resolveSibling("xblockscaner.json.tmp");
        try {
            Files.createDirectories(CONFIG_PATH.getParent());
            Files.writeString(tmp, GSON.toJson(data), StandardCharsets.UTF_8);
            // 原子替换，避免中断写入产生截断 JSON
            try {
                Files.move(tmp, CONFIG_PATH,
                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, CONFIG_PATH, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            System.err.println("[XBlockScaner] 保存配置失败: " + e.getMessage());
        }
    }

    public static class ConfigData {
        public boolean blockScanner = true;
        public int scanRadiusChunks = 9;
        public int hudHeightPercent = 25;
        public int toggleKeyCode = InputConstants.KEY_X;
        public int toggleKeyMods = 0;
        public int clearKeyCode = InputConstants.KEY_X;
        public int clearKeyMods = MOD_CTRL;
        public String keyCodeType = "glfw";
        public int configVersion = CONFIG_VERSION;
    }
}
