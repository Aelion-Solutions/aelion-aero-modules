package com.aelion.plugins.signs.module;

import com.aelion.aero.module.AeroModule;
import com.aelion.aero.module.bukkit.BukkitModuleContext;
import com.aelion.plugins.signs.SignsBootstrap;
import com.aelion.plugins.signs.platform.SignsPlatform;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.permissions.Permission;
import org.bukkit.plugin.InvalidDescriptionException;
import org.bukkit.plugin.PluginDescriptionFile;
import org.bukkit.plugin.PluginManager;

/** Signs loaded by Aero. Each version band has a subclass, named in its {@code aero-module.json}. */
public abstract class SignsModule implements AeroModule<BukkitModuleContext> {

    private final SignsPlatform platform;
    private final List<Permission> permissions = new ArrayList<Permission>();
    private PluginManager pluginManager;
    private ModuleHost host;
    private SignsBootstrap bootstrap;

    protected SignsModule(SignsPlatform platform) {
        this.platform = platform;
    }

    @Override
    public final void enable(BukkitModuleContext context) throws Exception {
        pluginManager = context.plugin().getServer().getPluginManager();
        host = new ModuleHost(context);
        bootstrap = new SignsBootstrap(host, platform);
        try {
            registerPermissions();
            bootstrap.enable();
        } catch (Exception | LinkageError e) {
            // Aero does not call disable() then.
            disable();
            throw e;
        }
    }

    @Override
    public final void reload() {
        if (bootstrap.isRunning()) {
            bootstrap.reload();
            return;
        }
        try {
            bootstrap.enable();
        } catch (RuntimeException | LinkageError e) {
            // The module stays loaded, so the next reload must find nothing registered.
            bootstrap.disable();
            throw e;
        }
    }

    @Override
    public final void disable() {
        host.stop();
        try {
            bootstrap.disable();
        } finally {
            for (Permission permission : permissions) {
                pluginManager.removePermission(permission);
            }
            permissions.clear();
        }
    }

    /**
     * Bukkit reads {@code plugin.yml} only for plugins. Without its defaults, operators would have
     * every permission, for example the one that switches off the forcefield.
     */
    private void registerPermissions() throws IOException, InvalidDescriptionException {
        try (InputStream in = SignsModule.class.getResourceAsStream("/plugin.yml")) {
            for (Permission permission : new PluginDescriptionFile(in).getPermissions()) {
                if (pluginManager.getPermission(permission.getName()) == null) {
                    pluginManager.addPermission(permission);
                    permissions.add(permission);
                }
            }
        }
    }
}
