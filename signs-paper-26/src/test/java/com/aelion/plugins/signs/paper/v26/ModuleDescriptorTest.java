package com.aelion.plugins.signs.paper.v26;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import org.bukkit.plugin.PluginDescriptionFile;
import org.junit.jupiter.api.Test;

class ModuleDescriptorTest {

    @Test
    void theSameJarIsThePluginAndTheModuleThatReplacesIt() throws Exception {
        JsonObject module;
        try (Reader reader = new InputStreamReader(resource("/aero-module.json"), StandardCharsets.UTF_8)) {
            module = JsonParser.parseReader(reader).getAsJsonObject();
        }
        PluginDescriptionFile plugin;
        try (InputStream in = resource("/plugin.yml")) {
            plugin = new PluginDescriptionFile(in);
        }

        assertEquals("signs", module.get("id").getAsString());
        assertEquals(plugin.getName(), module.get("replacesPlugin").getAsString());
        assertEquals(plugin.getVersion(), module.get("version").getAsString());
        // Aero's module API is not on the test class path, so only check that the class is there.
        String main = module.getAsJsonObject("main").get("bukkit").getAsString();
        resource("/" + main.replace('.', '/') + ".class").close();
        assertTrue(plugin.getPermissions().size() >= 4);
    }

    private static InputStream resource(String name) throws IOException {
        InputStream in = ModuleDescriptorTest.class.getResourceAsStream(name);
        if (in == null) {
            throw new IOException(name + " is missing");
        }
        return in;
    }
}
