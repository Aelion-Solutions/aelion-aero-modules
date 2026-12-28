package com.aelion.plugins.party;

import com.aelion.aero.module.ModuleContext;
import com.aelion.aero.module.ModuleSender;
import com.aelion.aero.module.ModuleText;
import java.util.UUID;

/** Reads the texts from {@code config.yml} and sends them. */
final class Messages {

    private final ModuleContext context;

    Messages(ModuleContext context) {
        this.context = context;
    }

    /**
     * Text without the prefix.
     *
     * @param values placeholder names and their values in turn
     */
    String plain(String key, Object... values) {
        String text = context.config().string("messages." + key, "").replaceAll("&(?=[0-9a-fk-orA-FK-OR])", "§");
        // One pass, so a value that looks like a placeholder stays as it is.
        StringBuilder filled = new StringBuilder();
        int at = 0;
        while (at < text.length()) {
            int length = 0;
            for (int i = 0; i < values.length && length == 0; i += 2) {
                String placeholder = "{" + values[i] + "}";
                if (text.startsWith(placeholder, at)) {
                    filled.append(values[i + 1]);
                    length = placeholder.length();
                }
            }
            if (length == 0) {
                filled.append(text.charAt(at));
                length = 1;
            }
            at += length;
        }
        return filled.toString();
    }

    ModuleText button(String key, String command) {
        return ModuleText.of(plain(key)).runCommand(command).hover("§7" + command);
    }

    void send(ModuleSender receiver, String key, Object... values) {
        String text = plain(key, values);
        if (!text.isEmpty()) {
            receiver.send(ModuleText.of(plain("prefix") + text));
        }
    }

    void send(UUID player, String key, Object... values) {
        context.player(player).ifPresent(online -> send(online, key, values));
    }

    void sendAll(Party party, String key, Object... values) {
        party.ids().forEach(member -> send(member, key, values));
    }
}
