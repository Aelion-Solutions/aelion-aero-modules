package com.aelion.plugins.signs.paper.v1_17;

import com.aelion.plugins.signs.module.SignsModule;
import com.aelion.plugins.signs.platform.BlockDataSignsPlatform;

/** Aelion Signs as an Aero module for Minecraft 1.17–1.20.6. */
public final class SignsPaperModule extends SignsModule {

    public SignsPaperModule() {
        super(new BlockDataSignsPlatform());
    }
}
