package com.aelion.plugins.luckperms;

import com.aelion.aero.module.AeroModule;
import com.aelion.aero.module.ModuleContext;

/** Start class on Bukkit, Spigot and Paper: everyone is on this server. */
public final class ServerLuckPermsModule implements AeroModule<ModuleContext> {

    private LuckPermsLink link;

    @Override
    public void enable(ModuleContext context) {
        Fleet fleet = new Fleet(context);
        link = new LuckPermsLink(context, fleet, new ServerContexts(fleet));
        link.start();
    }

    @Override
    public void disable() {
        link.stop();
    }
}
