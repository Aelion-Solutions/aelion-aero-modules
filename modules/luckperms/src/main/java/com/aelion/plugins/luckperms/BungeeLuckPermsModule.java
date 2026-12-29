package com.aelion.plugins.luckperms;

import com.aelion.aero.module.AeroModule;
import com.aelion.aero.module.bungee.BungeeModuleContext;
import net.md_5.bungee.api.connection.ProxiedPlayer;

/** Start class on BungeeCord and Waterfall. */
public final class BungeeLuckPermsModule implements AeroModule<BungeeModuleContext> {

    private LuckPermsLink link;

    @Override
    public void enable(BungeeModuleContext context) {
        Fleet fleet = new Fleet(context);
        link = new LuckPermsLink(context, fleet,
                new ProxyContexts<ProxiedPlayer>(fleet, player -> context.serverOf(player.getUniqueId())));
        link.start();
    }

    @Override
    public void disable() {
        link.stop();
    }
}
