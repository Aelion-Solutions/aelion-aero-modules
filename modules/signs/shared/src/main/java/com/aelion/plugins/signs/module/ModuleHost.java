package com.aelion.plugins.signs.module;

import com.aelion.aero.api.AeroFleetService;
import com.aelion.aero.module.ModuleCommand;
import com.aelion.aero.module.ModulePlayer;
import com.aelion.aero.module.ModuleSender;
import com.aelion.aero.module.bukkit.BukkitModuleContext;
import com.aelion.plugins.signs.command.SignsCommand;
import com.aelion.plugins.signs.host.SignsHost;
import com.aelion.plugins.signs.runtime.SignsTaskScheduler;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;

/** Signs as the Aero module {@code signs}. */
final class ModuleHost implements SignsHost {

    private final BukkitModuleContext context;
    private final Logger logger;
    private final ModuleTaskScheduler scheduler;

    ModuleHost(BukkitModuleContext context) {
        this.context = context;
        this.logger = new ModuleLogBridge(context.logger());
        this.scheduler = new ModuleTaskScheduler(context);
    }

    @Override
    public Plugin plugin() {
        return context.plugin();
    }

    @Override
    public Logger logger() {
        return logger;
    }

    @Override
    public String version() {
        return context.version();
    }

    @Override
    public File dataFolder() {
        return context.dataFolder().toFile();
    }

    /**
     * Signs has nested layouts that need Bukkit's own configuration classes, so this does not use
     * {@code context.config()}. Aero has already created the file.
     */
    @Override
    public FileConfiguration loadConfig() {
        YamlConfiguration config = YamlConfiguration.loadConfiguration(new File(dataFolder(), "config.yml"));
        try (InputStream defaults = ModuleHost.class.getResourceAsStream("/config.yml")) {
            if (defaults != null) {
                config.setDefaults(YamlConfiguration.loadConfiguration(
                        new InputStreamReader(defaults, StandardCharsets.UTF_8)));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return config;
    }

    @Override
    public AeroFleetService fleet() {
        return context.fleet();
    }

    @Override
    public SignsTaskScheduler scheduler() {
        return scheduler;
    }

    @Override
    public void registerListener(Listener listener) {
        context.registerListener(listener);
    }

    @Override
    public void registerCommand(SignsCommand command) {
        context.registerCommand(ModuleCommand.named(SignsCommand.NAME)
                .aliases("signs", "asign")
                .permission(SignsCommand.PERMISSION)
                .completer((sender, args) -> command.complete(args))
                .handler((sender, args) -> command.run(bukkit(sender), SignsCommand.NAME, args)));
    }

    /** Aero has checked the permission by now, so answers to RCON and command blocks may go to the console. */
    private static CommandSender bukkit(ModuleSender sender) {
        if (sender instanceof ModulePlayer) {
            return Bukkit.getPlayer(((ModulePlayer) sender).id());
        }
        return Bukkit.getConsoleSender();
    }

    @Override
    public void giveUp() {
        // Nothing is registered yet. A reload may start Signs later.
    }

    void stop() {
        scheduler.stop();
    }
}
