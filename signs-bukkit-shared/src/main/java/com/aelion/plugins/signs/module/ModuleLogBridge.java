package com.aelion.plugins.signs.module;

import com.aelion.aero.module.ModuleLogger;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;

/** Lets code that logs to {@link Logger} write to the module's log. */
final class ModuleLogBridge extends Logger {

    private final ModuleLogger target;
    private final SimpleFormatter formatter = new SimpleFormatter();

    ModuleLogBridge(ModuleLogger target) {
        super(null, null);
        this.target = target;
        setLevel(Level.INFO);
    }

    @Override
    public void log(LogRecord record) {
        if (!isLoggable(record.getLevel())) {
            return;
        }
        String message = formatter.formatMessage(record);
        int level = record.getLevel().intValue();
        if (level >= Level.SEVERE.intValue()) {
            target.error(message, record.getThrown());
        } else if (record.getThrown() != null) {
            target.warn(message, record.getThrown());
        } else if (level >= Level.WARNING.intValue()) {
            target.warn(message);
        } else {
            target.info(message);
        }
    }
}
