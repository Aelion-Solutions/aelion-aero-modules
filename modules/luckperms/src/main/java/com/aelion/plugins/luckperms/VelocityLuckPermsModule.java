package com.aelion.plugins.luckperms;

import com.aelion.aero.module.AeroModule;
import com.aelion.aero.module.velocity.VelocityModuleContext;
import com.velocitypowered.api.proxy.Player;

/** Start class on Velocity. */
public final class VelocityLuckPermsModule implements AeroModule<VelocityModuleContext> {

    private LuckPermsLink link;

    @Override
    public void enable(VelocityModuleContext context) {
        Fleet fleet = new Fleet(context);
        link = new LuckPermsLink(context, fleet,
                new ProxyContexts<Player>(fleet, player -> context.serverOf(player.getUniqueId())));
        link.start();
    }

    @Override
    public void disable() {
        link.stop();
    }
}
