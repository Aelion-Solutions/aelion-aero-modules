package com.aelion.plugins.signs.paper.v26;

import com.aelion.plugins.signs.module.SignsModule;

/** Aelion Signs as an Aero module for Paper 26.x. */
public final class SignsPaperModule extends SignsModule {

    public SignsPaperModule() {
        super(new PaperSignsPlatform());
    }
}
