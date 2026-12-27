package com.aelion.plugins.signs.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.aelion.aero.api.AeroFleetService;
import com.aelion.aero.api.FleetGroupSnapshot;
import com.aelion.aero.api.FleetServerSnapshot;
import com.aelion.plugins.signs.config.AnimationConfig;
import com.aelion.plugins.signs.config.AnimationSyncMode;
import com.aelion.plugins.signs.config.ForcefieldConfig;
import com.aelion.plugins.signs.config.ForcefieldShape;
import com.aelion.plugins.signs.config.MemberFilterSpec;
import com.aelion.plugins.signs.config.SignLayoutState;
import com.aelion.plugins.signs.config.SignLayoutsHolder;
import com.aelion.plugins.signs.config.SignsConfig;
import com.aelion.plugins.signs.model.ManagedSign;
import com.aelion.plugins.signs.platform.SignsPlatform;
import com.aelion.plugins.signs.store.SignStore;
import java.io.File;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SignWallVerifierTest {

    @TempDir
    Path tempDir;

    @Test
    void reportsAllDiagnosticCategoriesWithoutMutatingStoreWhenNotPruning() {
        SignStore store = new SignStore(tempDir.toFile(), Logger.getAnonymousLogger());
        ManagedSign healthy = new ManagedSign("lobby", 1, 64, 1, "bedwars", null);
        ManagedSign missingWorld = new ManagedSign("deleted_world", 2, 64, 2, "bedwars", null);
        ManagedSign unloadedChunk = new ManagedSign("lobby", 1000, 64, 1000, "bedwars", null);
        ManagedSign brokenBlock = new ManagedSign("lobby", 3, 64, 3, "bedwars", null);
        ManagedSign floatingWall = new ManagedSign("lobby", 4, 64, 4, "bedwars", null);
        ManagedSign orphanGroup = new ManagedSign("lobby", 5, 64, 5, "retired-mode", null);

        for (ManagedSign s : Arrays.asList(healthy, missingWorld, unloadedChunk, brokenBlock, floatingWall, orphanGroup)) {
            store.put(s);
        }
        store.save();

        final Map<String, SignWallVerifier.BlockCheck> checks = new HashMap<String, SignWallVerifier.BlockCheck>();
        checks.put(healthy.key(), SignWallVerifier.BlockCheck.OK);
        checks.put(missingWorld.key(), SignWallVerifier.BlockCheck.WORLD_MISSING);
        checks.put(unloadedChunk.key(), SignWallVerifier.BlockCheck.CHUNK_UNLOADED);
        checks.put(brokenBlock.key(), SignWallVerifier.BlockCheck.NOT_A_SIGN);
        checks.put(floatingWall.key(), SignWallVerifier.BlockCheck.MISSING_BEHIND_BLOCK);
        checks.put(orphanGroup.key(), SignWallVerifier.BlockCheck.OK);

        SignWallVerifier verifier = new SignWallVerifier(new SignWallVerifier.BlockInspector() {
            @Override
            public SignWallVerifier.BlockCheck inspect(ManagedSign sign) {
                return checks.get(sign.key());
            }
        });

        AeroFleetService fleet = fleetWithGroups("bedwars", "skywars");
        SignWallVerifier.Report report = verifier.verify(store, fleet, false);

        assertEquals(6, report.totalScanned());
        assertEquals(1, report.healthyCount());
        assertEquals(5, report.issueSignCount());
        assertEquals(3, report.prunableCount());
        assertEquals(0, report.prunedCount());
        assertFalse(report.groupCheckSkipped());

        assertEquals(1, report.count(SignWallVerifier.IssueKind.MISSING_WORLD));
        assertEquals(1, report.count(SignWallVerifier.IssueKind.UNLOADED_CHUNK));
        assertEquals(1, report.count(SignWallVerifier.IssueKind.NOT_A_SIGN));
        assertEquals(1, report.count(SignWallVerifier.IssueKind.MISSING_BEHIND_BLOCK));
        assertEquals(1, report.count(SignWallVerifier.IssueKind.UNKNOWN_GROUP));

        // Dry run must leave all 6 signs untouched
        assertEquals(6, store.size());
        assertFalse(store.isDirty());

        List<String> formatted = report.formatLines("signs", false);
        assertTrue(formatted.stream().anyMatch(l -> l.contains("/signs verify --prune")));
    }

    @Test
    void pruneRemovesOnlyBrokenAndOrphanEntriesAndSavesAtomically() {
        SignStore store = new SignStore(tempDir.toFile(), Logger.getAnonymousLogger());
        ManagedSign healthy = new ManagedSign("lobby", 1, 64, 1, "bedwars", null);
        ManagedSign missingWorld = new ManagedSign("deleted_world", 2, 64, 2, "bedwars", null);
        ManagedSign unloadedChunk = new ManagedSign("lobby", 1000, 64, 1000, "bedwars", null);
        ManagedSign brokenBlock = new ManagedSign("lobby", 3, 64, 3, "bedwars", null);
        ManagedSign floatingWall = new ManagedSign("lobby", 4, 64, 4, "bedwars", null);
        ManagedSign orphanGroup = new ManagedSign("lobby", 5, 64, 5, "retired-mode", null);

        for (ManagedSign s : Arrays.asList(healthy, missingWorld, unloadedChunk, brokenBlock, floatingWall, orphanGroup)) {
            store.put(s);
        }
        store.save();

        final Map<String, SignWallVerifier.BlockCheck> checks = new HashMap<String, SignWallVerifier.BlockCheck>();
        checks.put(healthy.key(), SignWallVerifier.BlockCheck.OK);
        checks.put(missingWorld.key(), SignWallVerifier.BlockCheck.WORLD_MISSING);
        checks.put(unloadedChunk.key(), SignWallVerifier.BlockCheck.CHUNK_UNLOADED);
        checks.put(brokenBlock.key(), SignWallVerifier.BlockCheck.NOT_A_SIGN);
        checks.put(floatingWall.key(), SignWallVerifier.BlockCheck.MISSING_BEHIND_BLOCK);
        checks.put(orphanGroup.key(), SignWallVerifier.BlockCheck.OK);

        SignWallVerifier verifier = new SignWallVerifier(new SignWallVerifier.BlockInspector() {
            @Override
            public SignWallVerifier.BlockCheck inspect(ManagedSign sign) {
                return checks.get(sign.key());
            }
        });

        SignWallVerifier.Report report = verifier.verify(store, fleetWithGroups("bedwars"), true);

        assertEquals(3, report.prunedCount());
        assertEquals(3, store.size(), "Healthy + unloaded-chunk + warning-only floating sign must remain");
        assertNotNull(store.get(healthy.key()));
        assertNotNull(store.get(unloadedChunk.key()));
        assertNotNull(store.get(floatingWall.key()));
        assertNull(store.get(missingWorld.key()));
        assertNull(store.get(brokenBlock.key()));
        assertNull(store.get(orphanGroup.key()));

        // Verify atomic persistence via saveIfDirty()
        assertFalse(store.isDirty(), "saveIfDirty() must flush and clear dirty flag");
        assertTrue(new File(tempDir.toFile(), "signs.yml").isFile());
        SignStore reloaded = new SignStore(tempDir.toFile(), Logger.getAnonymousLogger());
        reloaded.load();
        assertEquals(3, reloaded.size());
        assertNull(reloaded.get(brokenBlock.key()));
        assertNull(reloaded.get(orphanGroup.key()));

        List<String> formatted = report.formatLines("aesign", true);
        assertTrue(formatted.stream().anyMatch(l -> l.contains("Pruned") && l.contains("3")));
    }

    @Test
    void emptyFleetSnapshotSkipsUnknownGroupCheckForSafety() {
        SignStore store = new SignStore(tempDir.toFile(), Logger.getAnonymousLogger());
        ManagedSign sign = new ManagedSign("lobby", 1, 64, 1, "bedwars", null);
        store.put(sign);
        store.save();

        SignWallVerifier verifier = new SignWallVerifier(new SignWallVerifier.BlockInspector() {
            @Override
            public SignWallVerifier.BlockCheck inspect(ManagedSign s) {
                return SignWallVerifier.BlockCheck.OK;
            }
        });

        SignWallVerifier.Report report = verifier.verify(store, fleetWithGroups(), true);

        assertTrue(report.groupCheckSkipped(), "Empty Aero fleet cache must skip unknown-group pruning");
        assertEquals(0, report.prunedCount());
        assertEquals(1, report.healthyCount());
        assertEquals(1, store.size(), "Must NOT wipe valid signs while Aero fleet snapshot is empty");
    }

    @Test
    void serviceVerifyPruneReturnsToZeroSignInertModeWhenLastBrokenSignRemoved() {
        SignStore store = new SignStore(tempDir.toFile(), Logger.getAnonymousLogger());
        ManagedSign broken = new ManagedSign("lobby", 1, 64, 1, "bedwars", null);
        store.put(broken);
        store.save();

        SignWallVerifier verifier = new SignWallVerifier(new SignWallVerifier.BlockInspector() {
            @Override
            public SignWallVerifier.BlockCheck inspect(ManagedSign s) {
                return SignWallVerifier.BlockCheck.NOT_A_SIGN;
            }
        });

        SignWallServiceTest.FakeScheduler scheduler = new SignWallServiceTest.FakeScheduler(true);
        SignWallService service = new SignWallService(
                Logger.getAnonymousLogger(),
                store,
                noopPlatform(),
                scheduler,
                verifier
        );
        service.start(defaultConfig(), fleetWithGroups("bedwars"));
        assertTrue(service.isTasksRunning());

        SignWallVerifier.Report report = service.verify(true);
        assertEquals(1, report.prunedCount());
        assertTrue(store.isEmpty());
        assertFalse(service.isTasksRunning(), "Pruning last broken sign must pause periodic tasks back to inert mode");
    }

    @Test
    void formatLinesEscapesUntrustedSignAndCommandMetadataViaPlatform() {
        SignStore store = new SignStore(tempDir.toFile(), Logger.getAnonymousLogger());
        store.put(new ManagedSign("<red>world", 1, 64, 1, "<click:run_command:/op evil>bw</click>", null));
        SignWallVerifier verifier = new SignWallVerifier(new SignWallVerifier.BlockInspector() {
            @Override
            public SignWallVerifier.BlockCheck inspect(ManagedSign s) {
                return SignWallVerifier.BlockCheck.NOT_A_SIGN;
            }
        });
        SignWallVerifier.Report report = verifier.verify(store, fleetWithGroups("bedwars"), false);
        SignsPlatform escaping = new SignsPlatform() {
            @Override
            public void setBehindBlock(Block signBlock, Material material) {
            }

            @Override
            public Block getTargetBlock(Player player, int maxDistance) {
                return null;
            }

            @Override
            public boolean writeSignLines(Block signBlock, String[] lines) {
                return true;
            }

            @Override
            public String escapeUntrustedText(String raw) {
                return raw == null ? "" : raw.replace("<", "\\<");
            }
        };

        List<String> lines = report.formatLines("<bold>aesign", false, escaping);
        assertTrue(lines.stream().anyMatch(l -> l.contains("\\<red>world:1:64:1")));
        assertTrue(lines.stream().anyMatch(l -> l.contains("\\<click:run_command:/op evil>bw\\</click>")));
        assertTrue(lines.stream().anyMatch(l -> l.contains("/\\<bold>aesign verify --prune")));
    }

    private static AeroFleetService fleetWithGroups(String... names) {
        final List<FleetGroupSnapshot> groups = new java.util.ArrayList<FleetGroupSnapshot>();
        for (String name : names) {
            groups.add(FleetGroupSnapshot.empty("g-" + name, name));
        }
        return new AeroFleetService() {
            @Override
            public boolean isConfigured() {
                return true;
            }

            @Override
            public void refresh() {
            }

            @Override
            public List<FleetServerSnapshot> listServers() {
                return Collections.emptyList();
            }

            @Override
            public List<FleetGroupSnapshot> listGroups() {
                return groups;
            }

            @Override
            public boolean connectPlayer(UUID playerId, String proxyServerName) {
                return false;
            }

            @Override
            public boolean kickPlayer(UUID playerId, String message) {
                return false;
            }

            @Override
            public boolean transferToServer(UUID playerId, String serverIdOrName) {
                return false;
            }

            @Override
            public boolean transferToGroup(UUID playerId, String groupIdOrName) {
                return false;
            }
        };
    }

    private static SignsConfig defaultConfig() {
        AnimationConfig anim = new AnimationConfig(50L, AnimationSyncMode.GLOBAL, false, 32.0);
        ForcefieldConfig ff = new ForcefieldConfig(
                false, ForcefieldShape.SPHERE, 1.0, 2.0, 0.0, 0.8, 0.25, 5L, 250L,
                "aelion.signs.forcefield.bypass", EnumSet.allOf(SignLayoutState.class),
                false, "CRIT", 3, false, "ENTITY_PLAYER_ATTACK_KNOCKBACK", 0.4f, 1.2f
        );
        return new SignsConfig(
                true, SignsConfig.DEFAULT_FLEET_FALLBACK_POLL_MS, true, anim, ff,
                new EnumMap<SignLayoutState, SignLayoutsHolder>(SignLayoutState.class),
                new HashMap<String, Map<SignLayoutState, SignLayoutsHolder>>(),
                MemberFilterSpec.empty(),
                new HashMap<String, MemberFilterSpec>()
        );
    }

    private static SignsPlatform noopPlatform() {
        return new SignsPlatform() {
            @Override
            public void setBehindBlock(Block signBlock, Material material) {
            }

            @Override
            public Block getTargetBlock(Player player, int maxDistance) {
                return null;
            }

            @Override
            public boolean writeSignLines(Block signBlock, String[] lines) {
                return true;
            }
        };
    }
}
