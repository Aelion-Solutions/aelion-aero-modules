package com.aelion.plugins.signs.bukkit.v1_13;

import com.aelion.plugins.signs.module.SignsModule;
import com.aelion.plugins.signs.platform.BlockDataSignsPlatform;

/** Aelion Signs as an Aero module for Minecraft 1.13–1.16.5. */
public final class SignsBukkitModule extends SignsModule {

    public SignsBukkitModule() {
        super(new BlockDataSignsPlatform());
    }
}
