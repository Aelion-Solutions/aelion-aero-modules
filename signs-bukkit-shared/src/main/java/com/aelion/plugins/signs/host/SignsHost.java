package com.aelion.plugins.signs.host;

import com.aelion.aero.api.AeroFleetService;
import com.aelion.plugins.signs.command.SignsCommand;
import com.aelion.plugins.signs.runtime.SignsTaskScheduler;
import java.io.File;
import java.util.logging.Logger;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;

/** What Signs runs in: its own plugin, or Aero when it is loaded as a module. */
public interface SignsHost {

    /** Plugin to register events with. For a module this is Aero, so never disable it. */
    Plugin plugin();

    Logger logger();

    String version();

    /** Folder with {@code config.yml} and {@code signs.yml}. */
    File dataFolder();

    /** Read {@code config.yml} from disk, creating it first if it is missing. */
    FileConfiguration loadConfig();

    /** @return Aero's fleet service, or {@code null} if Aero is not there */
    AeroFleetService fleet();

    SignsTaskScheduler scheduler();

    void registerListener(Listener listener);

    void registerCommand(SignsCommand command);

    /** Signs cannot or must not run here. The reason is already logged. */
    void giveUp();
}
