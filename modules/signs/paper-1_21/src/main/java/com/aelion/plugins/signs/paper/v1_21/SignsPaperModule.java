package com.aelion.plugins.signs.paper.v1_21;

import com.aelion.plugins.signs.module.SignsModule;

/** Aelion Signs as an Aero module for Minecraft 1.21.x. */
public final class SignsPaperModule extends SignsModule {

    public SignsPaperModule() {
        super(new PaperSignsPlatform());
    }
}
