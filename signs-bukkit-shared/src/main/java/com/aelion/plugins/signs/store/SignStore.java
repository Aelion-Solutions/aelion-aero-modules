package com.aelion.plugins.signs.store;

import com.aelion.plugins.signs.model.ManagedSign;
import com.aelion.plugins.signs.runtime.SignsTaskScheduler;
import com.aelion.plugins.signs.util.Strings;
import java.io.File;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

public final class SignStore {

    private static final class ChunkKey {
        private final String world;
        private final int chunkX;
        private final int chunkZ;

        ChunkKey(String world, int chunkX, int chunkZ) {
            this.world = world;
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
        }

        @Override
        public boolean equals(Object obj) {
            if (this == obj) {
                return true;
            }
            if (!(obj instanceof ChunkKey)) {
                return false;
            }
            ChunkKey other = (ChunkKey) obj;
            return chunkX == other.chunkX
                    && chunkZ == other.chunkZ
                    && Objects.equals(world, other.world);
        }

        @Override
        public int hashCode() {
            int result = world == null ? 0 : world.hashCode();
            result = 31 * result + chunkX;
            result = 31 * result + chunkZ;
            return result;
        }
    }

    private final File dataFolder;
    private final Logger logger;
    private final File file;
    private final Object lock = new Object();
    private final Object ioLock = new Object();
    private final Map<String, ManagedSign> signs = new LinkedHashMap<String, ManagedSign>();
    private final Map<ChunkKey, Set<ManagedSign>> byChunk = new HashMap<ChunkKey, Set<ManagedSign>>();
    private boolean dirty;
    private long mutationGeneration;

    public SignStore(JavaPlugin plugin) {
        this(plugin.getDataFolder(), plugin.getLogger());
    }

    public SignStore(File dataFolder, Logger logger) {
        this.dataFolder = dataFolder;
        this.logger = logger == null ? Logger.getLogger(SignStore.class.getName()) : logger;
        this.file = new File(dataFolder, "signs.yml");
    }

    public File file() {
        return file;
    }

    public boolean isDirty() {
        synchronized (lock) {
            return dirty;
        }
    }

    public Collection<ManagedSign> all() {
        synchronized (lock) {
            return new ArrayList<ManagedSign>(signs.values());
        }
    }

    /**
     * O(1) lookup of managed signs in a specific chunk, returning an immutable empty list
     * without allocating when the chunk contains no managed signs.
     */
    public List<ManagedSign> inChunk(String world, int chunkX, int chunkZ) {
        if (world == null) {
            return Collections.emptyList();
        }
        synchronized (lock) {
            Set<ManagedSign> bucket = byChunk.get(new ChunkKey(world, chunkX, chunkZ));
            if (bucket == null || bucket.isEmpty()) {
                return Collections.emptyList();
            }
            return new ArrayList<ManagedSign>(bucket);
        }
    }

    public int size() {
        synchronized (lock) {
            return signs.size();
        }
    }

    public boolean isEmpty() {
        synchronized (lock) {
            return signs.isEmpty();
        }
    }

    public boolean containsKey(String key) {
        synchronized (lock) {
            return signs.containsKey(key);
        }
    }

    public ManagedSign get(String key) {
        synchronized (lock) {
            return signs.get(key);
        }
    }

    public ManagedSign getAt(String world, int x, int y, int z) {
        synchronized (lock) {
            return signs.get(world + ":" + x + ":" + y + ":" + z);
        }
    }

    public void put(ManagedSign sign) {
        synchronized (lock) {
            ManagedSign previous = signs.put(sign.key(), sign);
            if (previous != null) {
                unindexChunk(previous);
            }
            indexChunk(sign);
            dirty = true;
            mutationGeneration++;
        }
    }

    public boolean remove(String key) {
        synchronized (lock) {
            ManagedSign removed = signs.remove(key);
            if (removed != null) {
                unindexChunk(removed);
                dirty = true;
                mutationGeneration++;
                return true;
            }
            return false;
        }
    }

    public int removeAll() {
        synchronized (lock) {
            int size = signs.size();
            if (size > 0) {
                signs.clear();
                byChunk.clear();
                dirty = true;
                mutationGeneration++;
            }
            return size;
        }
    }

    public int removeWorld(String world) {
        synchronized (lock) {
            List<String> keys = new ArrayList<String>();
            for (ManagedSign sign : signs.values()) {
                if (sign.world().equalsIgnoreCase(world)) {
                    keys.add(sign.key());
                }
            }
            for (String key : keys) {
                ManagedSign removed = signs.remove(key);
                if (removed != null) {
                    unindexChunk(removed);
                }
            }
            if (!keys.isEmpty()) {
                dirty = true;
                mutationGeneration++;
            }
            return keys.size();
        }
    }

    public void load() {
        Map<String, ManagedSign> loaded = new LinkedHashMap<String, ManagedSign>();
        synchronized (ioLock) {
            if (file.exists()) {
                YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
                List<?> list = yaml.getList("signs");
                if (list == null) {
                    ConfigurationSection section = yaml.getConfigurationSection("signs");
                    if (section != null) {
                        for (String key : section.getKeys(false)) {
                            ConfigurationSection entry = section.getConfigurationSection(key);
                            if (entry != null) {
                                addFromSection(entry, loaded);
                            }
                        }
                    }
                } else {
                    for (Object raw : list) {
                        if (raw instanceof Map) {
                            @SuppressWarnings("unchecked")
                            Map<String, Object> typed = (Map<String, Object>) raw;
                            String world = readNonNullString(typed.get("world"));
                            int x = toInt(typed.get("x"));
                            int y = toInt(typed.get("y"));
                            int z = toInt(typed.get("z"));
                            String group = readNonNullString(typed.get("target-group"));
                            String filter = readNullableString(typed.get("template-filter"));
                            String layout = readNullableString(typed.get("layout"));
                            if (!Strings.isBlank(world) && !Strings.isBlank(group)) {
                                ManagedSign sign = new ManagedSign(world, x, y, z, group, filter, layout);
                                loaded.put(sign.key(), sign);
                            }
                        }
                    }
                }
            }
        }
        synchronized (lock) {
            signs.clear();
            byChunk.clear();
            for (ManagedSign sign : loaded.values()) {
                signs.put(sign.key(), sign);
                indexChunk(sign);
            }
            dirty = false;
            mutationGeneration++;
        }
    }

    /**
     * Save only if signs have been modified since load/save.
     * Prevents creating or overwriting an empty {@code signs.yml} on zero-sign servers.
     */
    public void saveIfDirty() {
        if (!isDirty()) {
            return;
        }
        save();
    }

    /**
     * Snapshots current signs immediately under lock and dispatches disk I/O off the main thread
     * via {@code scheduler}, falling back to synchronous {@link #save()} if unavailable.
     */
    public void saveAsync(SignsTaskScheduler scheduler) {
        if (scheduler == null || !scheduler.isEnabled()) {
            save();
            return;
        }
        final List<Map<String, Object>> snapshot;
        final long snapshotGeneration;
        synchronized (lock) {
            snapshot = buildYamlEntries();
            snapshotGeneration = mutationGeneration;
        }
        boolean dispatched = scheduler.runAsync(new Runnable() {
            @Override
            public void run() {
                writeSnapshotToDisk(snapshot, snapshotGeneration);
            }
        });
        if (!dispatched) {
            writeSnapshotToDisk(snapshot, snapshotGeneration);
        }
    }

    public void save() {
        List<Map<String, Object>> snapshot;
        long snapshotGeneration;
        synchronized (lock) {
            snapshot = buildYamlEntries();
            snapshotGeneration = mutationGeneration;
        }
        writeSnapshotToDisk(snapshot, snapshotGeneration);
    }

    private List<Map<String, Object>> buildYamlEntries() {
        List<Map<String, Object>> list = new ArrayList<Map<String, Object>>(signs.size());
        for (ManagedSign sign : signs.values()) {
            Map<String, Object> entry = new LinkedHashMap<String, Object>();
            entry.put("world", sign.world());
            entry.put("x", sign.x());
            entry.put("y", sign.y());
            entry.put("z", sign.z());
            entry.put("target-group", sign.targetGroup());
            if (sign.templateFilter() != null) {
                entry.put("template-filter", sign.templateFilter());
            }
            if (sign.layoutName() != null) {
                entry.put("layout", sign.layoutName());
            }
            list.add(entry);
        }
        return list;
    }

    private void writeSnapshotToDisk(List<Map<String, Object>> snapshot, long snapshotGeneration) {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("signs", snapshot);
        synchronized (ioLock) {
            try {
                if (!dataFolder.exists() && !dataFolder.mkdirs()) {
                    logger.warning("Could not create plugin data folder");
                }
                File tmp = new File(dataFolder, "signs.yml.tmp");
                yaml.save(tmp);
                Path tmpPath = tmp.toPath();
                Path targetPath = file.toPath();
                try {
                    Files.move(tmpPath, targetPath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException ignored) {
                    Files.move(tmpPath, targetPath, StandardCopyOption.REPLACE_EXISTING);
                }
                synchronized (lock) {
                    if (mutationGeneration == snapshotGeneration) {
                        dirty = false;
                    }
                }
            } catch (IOException e) {
                logger.log(Level.SEVERE, "Failed to save signs.yml", e);
            }
        }
    }

    private void indexChunk(ManagedSign sign) {
        ChunkKey key = new ChunkKey(sign.world(), sign.x() >> 4, sign.z() >> 4);
        Set<ManagedSign> bucket = byChunk.get(key);
        if (bucket == null) {
            bucket = new LinkedHashSet<ManagedSign>();
            byChunk.put(key, bucket);
        }
        bucket.add(sign);
    }

    private void unindexChunk(ManagedSign sign) {
        ChunkKey key = new ChunkKey(sign.world(), sign.x() >> 4, sign.z() >> 4);
        Set<ManagedSign> bucket = byChunk.get(key);
        if (bucket != null) {
            bucket.remove(sign);
            if (bucket.isEmpty()) {
                byChunk.remove(key);
            }
        }
    }

    private static void addFromSection(ConfigurationSection entry, Map<String, ManagedSign> target) {
        String world = entry.getString("world", "");
        String group = entry.getString("target-group", "");
        if (Strings.isBlank(world) || Strings.isBlank(group)) {
            return;
        }
        ManagedSign sign = new ManagedSign(
                world,
                entry.getInt("x"),
                entry.getInt("y"),
                entry.getInt("z"),
                group,
                entry.getString("template-filter"),
                entry.getString("layout")
        );
        target.put(sign.key(), sign);
    }

    private static String readNonNullString(Object raw) {
        return raw == null ? "" : String.valueOf(raw).trim();
    }

    private static String readNullableString(Object raw) {
        if (raw == null) {
            return null;
        }
        String value = String.valueOf(raw).trim();
        return value.isEmpty() ? null : value;
    }

    private static int toInt(Object value) {
        if (value instanceof Number) {
            return ((Number) value).intValue();
        }
        if (value == null) {
            return 0;
        }
        try {
            return Integer.parseInt(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
