package org.daemony.xblockscaner;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

import org.daemony.xblockscaner.config.ModConfigScreen;

/**
 * Mod Menu 集成：在模组列表点击本模组时打开配置界面。
 */
public class ModMenuIntegration implements ModMenuApi {

    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return ModConfigScreen::new;
    }
}
