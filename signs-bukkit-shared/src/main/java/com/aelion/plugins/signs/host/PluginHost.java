package com.aelion.plugins.signs.host;

import com.aelion.aero.api.AeroFleetService;
import com.aelion.plugins.signs.command.SignsCommand;
import com.aelion.plugins.signs.runtime.SignsTaskScheduler;
import java.io.File;
import java.util.logging.Logger;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

/** Signs as the plugin {@code AelionSigns}. */
public final class PluginHost implements SignsHost {

    private final JavaPlugin plugin;
    private final SignsTaskScheduler scheduler;

    public PluginHost(JavaPlugin plugin) {
        this.plugin = plugin;
        this.scheduler = new SignsTaskScheduler.BukkitSchedulerAdapter(plugin);
    }

    @Override
    public Plugin plugin() {
        return plugin;
    }

    @Override
    public Logger logger() {
        return plugin.getLogger();
    }

    @Override
    public String version() {
        return plugin.getDescription().getVersion();
    }

    @Override
    public File dataFolder() {
        return plugin.getDataFolder();
    }

    @Override
    public FileConfiguration loadConfig() {
        plugin.saveDefaultConfig();
        plugin.reloadConfig();
        return plugin.getConfig();
    }

    @Override
    public AeroFleetService fleet() {
        RegisteredServiceProvider<AeroFleetService> rsp =
                plugin.getServer().getServicesManager().getRegistration(AeroFleetService.class);
        return rsp == null ? null : rsp.getProvider();
    }

    @Override
    public SignsTaskScheduler scheduler() {
        return scheduler;
    }

    @Override
    public void registerListener(Listener listener) {
        plugin.getServer().getPluginManager().registerEvents(listener, plugin);
    }

    @Override
    public void registerCommand(SignsCommand command) {
        PluginCommand pluginCommand = plugin.getCommand(SignsCommand.NAME);
        if (pluginCommand != null) {
            pluginCommand.setExecutor(command);
            pluginCommand.setTabCompleter(command);
        }
    }

    @Override
    public void giveUp() {
        plugin.getServer().getPluginManager().disablePlugin(plugin);
    }
}
