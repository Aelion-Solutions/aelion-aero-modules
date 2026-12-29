package com.aelion.plugins.signs.bukkit.v1_8;

import com.aelion.plugins.signs.module.SignsModule;
import com.aelion.plugins.signs.platform.LegacySignsPlatform;

/** Aelion Signs as an Aero module for Minecraft 1.8–1.12.2. */
public final class SignsBukkitModule extends SignsModule {

    public SignsBukkitModule() {
        super(new LegacySignsPlatform());
    }
}
