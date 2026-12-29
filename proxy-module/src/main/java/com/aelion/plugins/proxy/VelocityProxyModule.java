package com.aelion.plugins.proxy;

import com.aelion.aero.module.AeroModule;
import com.aelion.aero.module.velocity.VelocityModuleContext;
import com.velocitypowered.api.event.ResultedEvent.ComponentResult;
import com.velocitypowered.api.event.connection.LoginEvent;
import com.velocitypowered.api.event.player.ServerPostConnectEvent;
import com.velocitypowered.api.event.player.ServerPreConnectEvent;
import com.velocitypowered.api.event.player.ServerPreConnectEvent.ServerResult;
import com.velocitypowered.api.event.proxy.ProxyPingEvent;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.velocitypowered.api.proxy.server.ServerPing;
import java.io.IOException;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

/** Start class on Velocity. */
public final class VelocityProxyModule implements AeroModule<VelocityModuleContext> {

    private static final short NORMAL = 0;
    /** Before party moves, which would otherwise try to bring everyone along. */
    private static final short EARLY = 16383;
    /** After plugins that pick another server. */
    private static final short LAST = -32768;
    /** Understands both colour codes and {@code §x§R§R§G§G§B§B}. */
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .hexColors().useUnusualXRepeatedCharacterHexFormat().build();

    private ProxyFeatures features;

    @Override
    public void enable(VelocityModuleContext context) throws IOException {
        features = new ProxyFeatures(context, new VelocityPlatform(context.proxy()));
        features.enable();
        context.subscribe(ProxyPingEvent.class, NORMAL, this::onPing);
        context.subscribe(LoginEvent.class, NORMAL, this::onLogin);
        context.subscribe(ServerPreConnectEvent.class, EARLY, this::onConnect);
        context.subscribe(ServerPreConnectEvent.class, LAST, this::onConnect);
        context.subscribe(ServerPostConnectEvent.class, NORMAL, event ->
                features.showTabList(event.getPlayer().getUniqueId(), event.getPlayer().getUsername()));
    }

    @Override
    public void reload() throws IOException {
        features.reload();
    }

    @Override
    public void disable() {
        features.disable();
    }

    private void onPing(ProxyPingEvent event) {
        ServerPing.Builder ping = event.getPing().asBuilder();
        ProxyFeatures.ServerList shown = features.serverList(ping.getOnlinePlayers(), ping.getMaximumPlayers());
        ping.maximumPlayers(shown.max());
        if (shown.text() != null) {
            ping.description(LEGACY.deserialize(shown.text()));
        }
        if (shown.version() != null) {
            // Clients show the version only if it is not their own.
            ping.version(new ServerPing.Version(-1, shown.version()));
        }
        event.setPing(ping.build());
    }

    private void onLogin(LoginEvent event) {
        if (!event.getResult().isAllowed()) {
            return;
        }
        Player player = event.getPlayer();
        String refusal = features.refuseLogin(player.getUniqueId(), player.getUsername(), player::hasPermission);
        if (refusal != null) {
            event.setResult(ComponentResult.denied(LEGACY.deserialize(refusal)));
        }
    }

    private void onConnect(ServerPreConnectEvent event) {
        RegisteredServer target = event.getResult().getServer().orElse(null);
        if (target == null) {
            return;
        }
        Player player = event.getPlayer();
        String refusal = features.refuseServer(player.getUniqueId(), player.getUsername(), player::hasPermission,
                target.getServerInfo().getName());
        if (refusal == null) {
            return;
        }
        event.setResult(ServerResult.denied());
        Component text = LEGACY.deserialize(refusal);
        if (player.getCurrentServer().isPresent()) {
            player.sendMessage(text);
        } else {
            // Nowhere to stay: just logged in, or the player's server went down.
            player.disconnect(text);
        }
    }

    private record VelocityPlatform(ProxyServer proxy) implements ProxyFeatures.Platform {

        @Override
        public void disconnect(UUID player, String text) {
            proxy.getPlayer(player).ifPresent(online -> online.disconnect(LEGACY.deserialize(text)));
        }

        @Override
        public void showTabList(UUID player, String header, String footer) {
            proxy.getPlayer(player).ifPresent(online ->
                    online.sendPlayerListHeaderAndFooter(LEGACY.deserialize(header), LEGACY.deserialize(footer)));
        }

        @Override
        public int ownPlayerLimit() {
            return proxy.getConfiguration().getShowMaxPlayers();
        }
    }
}
