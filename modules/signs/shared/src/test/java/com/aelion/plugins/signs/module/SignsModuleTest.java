package com.aelion.plugins.signs.module;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.aelion.aero.api.AeroFleetService;
import com.aelion.aero.module.ModuleCommand;
import com.aelion.aero.module.ModuleLogger;
import com.aelion.aero.module.ModuleScheduler;
import com.aelion.aero.module.ModuleTask;
import com.aelion.aero.module.bukkit.BukkitModuleContext;
import com.aelion.plugins.signs.platform.LegacySignsPlatform;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SignsModuleTest {

    private static final class TestModule extends SignsModule {
        TestModule() {
            super(new LegacySignsPlatform());
        }
    }

    @TempDir
    Path folder;

    private final Map<String, Permission> permissions = new HashMap<String, Permission>();
    private final List<ModuleCommand> commands = new ArrayList<ModuleCommand>();
    private final List<String> log = new ArrayList<String>();
    private final List<String> aeroDisabled = new ArrayList<String>();
    private int listeners;
    private int activeTimers;
    private boolean commandTaken;
    private final TestModule module = new TestModule();

    @Test
    void registersTheCommandAndThePermissionDefaultsOfThePlugin() throws Exception {
        module.enable(context());

        assertEquals("aesign", commands.get(0).name());
        assertEquals(Arrays.asList("signs", "asign"), commands.get(0).aliases());
        assertEquals("aelion.signs.admin", commands.get(0).permission());
        assertEquals(PermissionDefault.OP, permissions.get("aelion.signs.admin").getDefault());
        assertEquals(PermissionDefault.FALSE, permissions.get("aelion.signs.join-full").getDefault());
        assertEquals(1, listeners);

        module.disable();
        assertTrue(permissions.isEmpty());
        assertTrue(aeroDisabled.isEmpty());
    }

    @Test
    void loadsSignsFromTheModuleFolderAndStopsItsTasks() throws Exception {
        write("signs.yml", "signs:\n- {world: world, x: 1, y: 64, z: 2, target-group: bedwars}\n");

        module.enable(context());
        assertTrue(log.toString().contains("enabled with 1 signs"), log.toString());
        assertTrue(activeTimers > 0);

        module.disable();
        assertEquals(0, activeTimers);
    }

    @Test
    void switchedOffInTheConfigItLeavesAeroRunningAndCanStartOnReload() throws Exception {
        write("config.yml", "enabled: false\n");
        module.enable(context());
        assertTrue(commands.isEmpty());
        assertEquals(0, listeners);
        assertTrue(aeroDisabled.isEmpty());

        write("config.yml", "enabled: true\n");
        module.reload();
        module.reload();
        assertEquals(1, commands.size());
        assertEquals(1, listeners);
    }

    @Test
    void cleansUpWhenItCannotStartOnReload() throws Exception {
        write("signs.yml", "signs:\n- {world: world, x: 1, y: 64, z: 2, target-group: bedwars}\n");
        write("config.yml", "enabled: false\n");
        module.enable(context());

        write("config.yml", "enabled: true\n");
        commandTaken = true;
        assertThrows(IllegalStateException.class, module::reload);
        assertEquals(0, activeTimers);

        commandTaken = false;
        module.reload();
        assertEquals(1, commands.size());
    }

    @Test
    void cleansUpWhenItCannotStart() throws Exception {
        write("signs.yml", "signs:\n- {world: world, x: 1, y: 64, z: 2, target-group: bedwars}\n");
        commandTaken = true;

        assertThrows(IllegalStateException.class, () -> module.enable(context()));
        assertTrue(permissions.isEmpty());
        assertEquals(0, activeTimers);
        assertFalse(log.toString().contains("enabled with"));
    }

    @AfterEach
    void removeServer() throws Exception {
        setServer(null);
    }

    /** Bukkit asks its server when a permission is created, and setServer() works only once. */
    private static void setServer(Server server) throws Exception {
        Field field = Bukkit.class.getDeclaredField("server");
        field.setAccessible(true);
        field.set(null, server);
    }

    private void write(String file, String content) throws Exception {
        Files.write(folder.resolve(file), content.getBytes(StandardCharsets.UTF_8));
    }

    private BukkitModuleContext context() throws Exception {
        PluginManager manager = fake(PluginManager.class, (proxy, method, args) -> {
            switch (method.getName()) {
                case "getPermission":
                    return permissions.get(args[0]);
                case "addPermission":
                    permissions.put(((Permission) args[0]).getName(), (Permission) args[0]);
                    return null;
                case "removePermission":
                    permissions.remove(((Permission) args[0]).getName());
                    return null;
                case "disablePlugin":
                    aeroDisabled.add("disabled");
                    return null;
                case "getPermissionSubscriptions":
                    return Collections.emptySet();
                case "recalculatePermissionDefaults":
                    return null;
                default:
                    throw new UnsupportedOperationException(method.toString());
            }
        });
        Server server = fake(Server.class, (proxy, method, args) -> manager);
        setServer(server);
        Plugin aero = fake(Plugin.class, (proxy, method, args) ->
                "isEnabled".equals(method.getName()) ? (Object) Boolean.TRUE : server);
        ModuleLogger logger = fake(ModuleLogger.class, (proxy, method, args) -> {
            log.add(String.valueOf(args[0]));
            return null;
        });
        ModuleScheduler scheduler = fake(ModuleScheduler.class, (proxy, method, args) -> {
            assertEquals("runRepeating", method.getName());
            activeTimers++;
            return fake(ModuleTask.class, (task, call, none) -> {
                activeTimers--;
                return null;
            });
        });
        AeroFleetService fleet = fake(AeroFleetService.class, (proxy, method, args) -> {
            if (method.getReturnType() == boolean.class) {
                return Boolean.TRUE;
            }
            return method.getReturnType() == List.class ? Collections.emptyList() : null;
        });
        return fake(BukkitModuleContext.class, (proxy, method, args) -> {
            switch (method.getName()) {
                case "plugin":
                    return aero;
                case "version":
                    return "1.2.3";
                case "logger":
                    return logger;
                case "dataFolder":
                    return folder;
                case "fleet":
                    return fleet;
                case "scheduler":
                    return scheduler;
                case "registerListener":
                    listeners++;
                    return null;
                case "registerCommand":
                    if (commandTaken) {
                        throw new IllegalStateException("The command /aesign already exists");
                    }
                    commands.add((ModuleCommand) args[0]);
                    return null;
                default:
                    throw new UnsupportedOperationException(method.toString());
            }
        });
    }

    private static <T> T fake(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, handler));
    }
}
