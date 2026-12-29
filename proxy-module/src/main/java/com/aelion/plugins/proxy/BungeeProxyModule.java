package com.aelion.plugins.proxy;

import com.aelion.aero.module.AeroModule;
import com.aelion.aero.module.bungee.BungeeModuleContext;
import java.io.IOException;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.md_5.bungee.api.ProxyServer;
import net.md_5.bungee.api.ServerPing;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.config.ListenerInfo;
import net.md_5.bungee.api.config.ServerInfo;
import net.md_5.bungee.api.connection.ProxiedPlayer;
import net.md_5.bungee.api.event.PostLoginEvent;
import net.md_5.bungee.api.event.ProxyPingEvent;
import net.md_5.bungee.api.event.ServerConnectEvent;
import net.md_5.bungee.api.event.ServerSwitchEvent;
import net.md_5.bungee.api.plugin.Listener;
import net.md_5.bungee.event.EventHandler;
import net.md_5.bungee.event.EventPriority;

/** Start class on BungeeCord and Waterfall. */
public final class BungeeProxyModule implements AeroModule<BungeeModuleContext> {

    private ProxyFeatures features;

    @Override
    public void enable(BungeeModuleContext context) throws IOException {
        features = new ProxyFeatures(context, new BungeePlatform(context.proxy()));
        features.enable();
        context.registerListener(new Events(features, context.proxy()));
    }

    @Override
    public void reload() throws IOException {
        features.reload();
    }

    @Override
    public void disable() {
        features.disable();
    }

    private static TextComponent component(String text) {
        return new TextComponent(TextComponent.fromLegacyText(text));
    }

    /** Public, because BungeeCord can't call other listeners. */
    public static final class Events implements Listener {

        /** After Aero's check at HIGHEST; the order within one priority is random. */
        private static final byte LAST = EventPriority.HIGHEST + 1;

        private final ProxyFeatures features;
        private final ProxyServer proxy;

        private Events(ProxyFeatures features, ProxyServer proxy) {
            this.features = features;
            this.proxy = proxy;
        }

        @EventHandler
        public void onPing(ProxyPingEvent event) {
            ServerPing ping = event.getResponse();
            if (ping == null || ping.getPlayers() == null) {
                return;
            }
            ServerPing.Players players = ping.getPlayers();
            ProxyFeatures.ServerList shown = features.serverList(players.getOnline(), players.getMax());
            players.setMax(shown.max());
            if (shown.text() != null) {
                ping.setDescriptionComponent(component(shown.text()));
            }
            if (shown.version() != null) {
                // Clients show the version only if it is not their own.
                ping.setVersion(new ServerPing.Protocol(shown.version(), -1));
            }
            event.setResponse(ping);
        }

        /** Not LoginEvent, because permissions are not known there yet. */
        @EventHandler
        public void onLogin(PostLoginEvent event) {
            ProxiedPlayer player = event.getPlayer();
            String refusal = features.refuseLogin(player.getUniqueId(), player.getName(), player::hasPermission);
            if (refusal != null) {
                player.disconnect(component(refusal));
            }
        }

        @EventHandler(priority = EventPriority.LOW)
        public void onConnect(ServerConnectEvent event) {
            check(event, false);
        }

        /** Again, after plugins that pick another server. */
        @EventHandler(priority = LAST)
        public void onConnectLast(ServerConnectEvent event) {
            check(event, true);
        }

        private void check(ServerConnectEvent event, boolean last) {
            ProxiedPlayer player = event.getPlayer();
            boolean canStay = player.getServer() != null && switch (event.getReason()) {
                case JOIN_PROXY, LOBBY_FALLBACK, SERVER_DOWN_REDIRECT, KICK_REDIRECT -> false;
                default -> true;
            };
            // Without a server to stay on, others may still pick a new one.
            if (event.isCancelled() || event.getTarget() == null || !canStay && !last) {
                return;
            }
            String refusal = features.refuseServer(player.getUniqueId(), player.getName(), player::hasPermission,
                    event.getTarget().getName());
            if (refusal == null) {
                return;
            }
            if (canStay) {
                player.sendMessage(component(refusal));
            } else {
                String lobby = features.openLobby();
                ServerInfo open = lobby == null ? null : proxy.getServerInfo(lobby);
                if (open != null) {
                    event.setTarget(open);
                    return;
                }
                // First, because BungeeCord does not accept a cancelled event without a server.
                player.disconnect(component(refusal));
            }
            event.setCancelled(true);
        }

        @EventHandler
        public void onSwitch(ServerSwitchEvent event) {
            features.showTabList(event.getPlayer().getUniqueId(), event.getPlayer().getName());
        }
    }

    private record BungeePlatform(ProxyServer proxy) implements ProxyFeatures.Platform {

        private void with(UUID id, Consumer<ProxiedPlayer> action) {
            ProxiedPlayer player = proxy.getPlayer(id);
            if (player != null) {
                action.accept(player);
            }
        }

        @Override
        public void disconnect(UUID player, String text) {
            with(player, online -> online.disconnect(component(text)));
        }

        @Override
        public void showTabList(UUID player, String header, String footer) {
            with(player, online -> online.setTabHeader(component(header), component(footer)));
        }

        @Override
        public int ownPlayerLimit() {
            return proxy.getConfig().getListeners().stream().mapToInt(ListenerInfo::getMaxPlayers).max().orElse(0);
        }

        @Override
        public Collection<String> servers() {
            return List.copyOf(proxy.getServers().keySet());
        }
    }
}
