package com.aelion.plugins.signs.runtime;

import com.aelion.aero.api.AeroFleetService;
import com.aelion.aero.api.FleetGroupSnapshot;
import com.aelion.plugins.signs.model.ManagedSign;
import com.aelion.plugins.signs.platform.SignsPlatform;
import com.aelion.plugins.signs.store.SignStore;
import com.aelion.plugins.signs.util.Strings;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Sign;

/**
 * Scans every managed sign in {@link SignStore} for world/block/behind-block/group health issues
 * and optionally prunes broken/orphan entries atomically.
 */
public final class SignWallVerifier {

    private static final int MAX_DETAIL_LINES = 25;

    public enum IssueKind {
        MISSING_WORLD("missing/unloaded world", true),
        UNLOADED_CHUNK("chunk not loaded (skipped block check)", false),
        NOT_A_SIGN("block is no longer a sign", true),
        MISSING_BEHIND_BLOCK("wall sign missing solid behind-block", false),
        UNKNOWN_GROUP("group not present in Aero fleet snapshot", true);

        private final String label;
        private final boolean prunable;

        IssueKind(String label, boolean prunable) {
            this.label = label;
            this.prunable = prunable;
        }

        public String label() {
            return label;
        }

        public boolean prunable() {
            return prunable;
        }
    }

    public enum BlockCheck {
        WORLD_MISSING,
        CHUNK_UNLOADED,
        NOT_A_SIGN,
        MISSING_BEHIND_BLOCK,
        OK
    }

    /**
     * Abstraction over world/block inspection so verification is cleanly unit-testable.
     */
    public interface BlockInspector {
        BlockCheck inspect(ManagedSign sign);
    }

    public static final class SignDiagnostic {
        private final ManagedSign sign;
        private final Set<IssueKind> issues;

        public SignDiagnostic(ManagedSign sign, Set<IssueKind> issues) {
            this.sign = sign;
            this.issues = Collections.unmodifiableSet(EnumSet.copyOf(issues));
        }

        public ManagedSign sign() {
            return sign;
        }

        public Set<IssueKind> issues() {
            return issues;
        }

        public boolean isPrunable() {
            for (IssueKind kind : issues) {
                if (kind.prunable()) {
                    return true;
                }
            }
            return false;
        }
    }

    public static final class Report {
        private final int totalScanned;
        private final int healthyCount;
        private final int prunableCount;
        private final int prunedCount;
        private final boolean groupCheckSkipped;
        private final List<SignDiagnostic> diagnostics;
        private final Map<IssueKind, Integer> countsByKind;

        public Report(
                int totalScanned,
                int healthyCount,
                int prunableCount,
                int prunedCount,
                boolean groupCheckSkipped,
                List<SignDiagnostic> diagnostics,
                Map<IssueKind, Integer> countsByKind
        ) {
            this.totalScanned = totalScanned;
            this.healthyCount = healthyCount;
            this.prunableCount = prunableCount;
            this.prunedCount = prunedCount;
            this.groupCheckSkipped = groupCheckSkipped;
            this.diagnostics = Collections.unmodifiableList(new ArrayList<SignDiagnostic>(diagnostics));
            this.countsByKind = Collections.unmodifiableMap(new EnumMap<IssueKind, Integer>(countsByKind));
        }

        public int totalScanned() {
            return totalScanned;
        }

        public int healthyCount() {
            return healthyCount;
        }

        public int issueSignCount() {
            return diagnostics.size();
        }

        public int prunableCount() {
            return prunableCount;
        }

        public int prunedCount() {
            return prunedCount;
        }

        public boolean groupCheckSkipped() {
            return groupCheckSkipped;
        }

        public List<SignDiagnostic> diagnostics() {
            return diagnostics;
        }

        public int count(IssueKind kind) {
            Integer val = countsByKind.get(kind);
            return val == null ? 0 : val.intValue();
        }

        public List<String> formatLines(String commandLabel, boolean pruneRequested) {
            return formatLines(commandLabel, pruneRequested, null);
        }

        public List<String> formatLines(String commandLabel, boolean pruneRequested, SignsPlatform platform) {
            String cmd = escape(platform, Strings.isBlank(commandLabel) ? "aesign" : commandLabel);
            List<String> lines = new ArrayList<String>();
            if (totalScanned == 0) {
                lines.add("&aSign Wall Verify: &f0 &amanaged signs registered (nothing to check).");
                return lines;
            }
            lines.add("&6Sign Wall Verify &7(&f" + totalScanned + " &7scanned, &a" + healthyCount
                    + " &7healthy, " + (diagnostics.isEmpty() ? "&a0" : "&c" + diagnostics.size())
                    + " &7with issues)");
            if (groupCheckSkipped) {
                lines.add("&eNote: Aero fleet snapshot is empty — unknown-group check skipped for safety.");
            }
            if (!diagnostics.isEmpty()) {
                StringBuilder summary = new StringBuilder("&7Summary: ");
                boolean first = true;
                for (IssueKind kind : IssueKind.values()) {
                    int n = count(kind);
                    if (n <= 0) {
                        continue;
                    }
                    if (!first) {
                        summary.append("&7, ");
                    }
                    summary.append(kind.prunable() ? "&c" : "&e")
                            .append(n)
                            .append(" ")
                            .append(kind.label());
                    first = false;
                }
                lines.add(summary.toString());

                int shown = 0;
                for (SignDiagnostic diag : diagnostics) {
                    if (shown >= MAX_DETAIL_LINES) {
                        lines.add("&7... and &f" + (diagnostics.size() - shown) + " &7more.");
                        break;
                    }
                    lines.add("  &7- &f" + escape(platform, diag.sign().key())
                            + " &7[group=&e" + escape(platform, diag.sign().targetGroup()) + "&7]: "
                            + formatIssues(diag.issues()));
                    shown++;
                }
            }

            if (pruneRequested) {
                if (prunedCount > 0) {
                    lines.add("&aPruned &f" + prunedCount + " &abroken/orphan sign(s) and saved signs.yml.");
                } else {
                    lines.add("&7No prunable broken/orphan signs found.");
                }
            } else if (prunableCount > 0) {
                lines.add("&eRun &f/" + cmd + " verify --prune &eto safely remove &f"
                        + prunableCount + " &ebroken/orphan sign(s).");
            }
            return lines;
        }

        private static String escape(SignsPlatform platform, String raw) {
            if (raw == null) {
                return "";
            }
            return platform == null ? raw : platform.escapeUntrustedText(raw);
        }

        private static String formatIssues(Set<IssueKind> issues) {
            StringBuilder sb = new StringBuilder();
            boolean first = true;
            for (IssueKind kind : issues) {
                if (!first) {
                    sb.append("&7, ");
                }
                sb.append(kind.prunable() ? "&c" : "&e").append(kind.label());
                first = false;
            }
            return sb.toString();
        }
    }

    private final BlockInspector inspector;

    public SignWallVerifier(SignsPlatform platform) {
        this(new BukkitBlockInspector(platform));
    }

    public SignWallVerifier(BlockInspector inspector) {
        this.inspector = inspector;
    }

    /**
     * Inspects all signs in {@code store} against world/block state and Aero's current fleet groups.
     * When {@code prune} is {@code true}, removes broken/orphan signs and saves atomically via
     * {@link SignStore#saveIfDirty()}.
     */
    public Report verify(SignStore store, AeroFleetService fleet, boolean prune) {
        List<ManagedSign> snapshot = new ArrayList<ManagedSign>(store.all());
        Set<String> knownGroups = collectKnownGroups(fleet);
        boolean groupCheckSkipped = knownGroups.isEmpty();

        Map<IssueKind, Integer> counts = new EnumMap<IssueKind, Integer>(IssueKind.class);
        for (IssueKind kind : IssueKind.values()) {
            counts.put(kind, Integer.valueOf(0));
        }

        List<SignDiagnostic> diagnostics = new ArrayList<SignDiagnostic>();
        List<String> keysToPrune = new ArrayList<String>();
        int healthy = 0;

        for (ManagedSign sign : snapshot) {
            EnumSet<IssueKind> issues = EnumSet.noneOf(IssueKind.class);
            BlockCheck blockCheck = inspector.inspect(sign);
            switch (blockCheck) {
                case WORLD_MISSING:
                    issues.add(IssueKind.MISSING_WORLD);
                    break;
                case CHUNK_UNLOADED:
                    issues.add(IssueKind.UNLOADED_CHUNK);
                    break;
                case NOT_A_SIGN:
                    issues.add(IssueKind.NOT_A_SIGN);
                    break;
                case MISSING_BEHIND_BLOCK:
                    issues.add(IssueKind.MISSING_BEHIND_BLOCK);
                    break;
                case OK:
                default:
                    break;
            }

            if (!groupCheckSkipped) {
                String target = sign.targetGroup() == null
                        ? ""
                        : sign.targetGroup().trim().toLowerCase(Locale.ROOT);
                if (!knownGroups.contains(target)) {
                    issues.add(IssueKind.UNKNOWN_GROUP);
                }
            }

            if (issues.isEmpty()) {
                healthy++;
            } else {
                for (IssueKind kind : issues) {
                    counts.put(kind, Integer.valueOf(counts.get(kind).intValue() + 1));
                }
                SignDiagnostic diag = new SignDiagnostic(sign, issues);
                diagnostics.add(diag);
                if (diag.isPrunable()) {
                    keysToPrune.add(sign.key());
                }
            }
        }

        int pruned = 0;
        if (prune && !keysToPrune.isEmpty()) {
            for (String key : keysToPrune) {
                if (store.remove(key)) {
                    pruned++;
                }
            }
            store.saveIfDirty();
        }

        return new Report(
                snapshot.size(),
                healthy,
                keysToPrune.size(),
                pruned,
                groupCheckSkipped,
                diagnostics,
                counts
        );
    }

    private static Set<String> collectKnownGroups(AeroFleetService fleet) {
        if (fleet == null || !fleet.isConfigured()) {
            return Collections.emptySet();
        }
        List<FleetGroupSnapshot> groups = fleet.listGroups();
        if (groups == null || groups.isEmpty()) {
            return Collections.emptySet();
        }
        Set<String> names = new HashSet<String>();
        for (FleetGroupSnapshot group : groups) {
            if (group != null && !Strings.isBlank(group.name())) {
                names.add(group.name().trim().toLowerCase(Locale.ROOT));
            }
        }
        return names;
    }

    public static final class BukkitBlockInspector implements BlockInspector {

        private final SignsPlatform platform;

        public BukkitBlockInspector(SignsPlatform platform) {
            this.platform = platform;
        }

        @Override
        public BlockCheck inspect(ManagedSign sign) {
            if (sign == null || Bukkit.getServer() == null) {
                return BlockCheck.WORLD_MISSING;
            }
            World world = Bukkit.getWorld(sign.world());
            if (world == null) {
                return BlockCheck.WORLD_MISSING;
            }
            if (!world.isChunkLoaded(sign.x() >> 4, sign.z() >> 4)) {
                return BlockCheck.CHUNK_UNLOADED;
            }
            Block block = world.getBlockAt(sign.x(), sign.y(), sign.z());
            if (!(block.getState() instanceof Sign)) {
                return BlockCheck.NOT_A_SIGN;
            }
            if (platform != null) {
                BlockFace attached = platform.getWallSignAttachedFace(block);
                if (attached != null) {
                    int bx = block.getX() + attached.getModX();
                    int bz = block.getZ() + attached.getModZ();
                    if (!world.isChunkLoaded(bx >> 4, bz >> 4)) {
                        return BlockCheck.CHUNK_UNLOADED;
                    }
                    Block behind = block.getRelative(attached);
                    if (behind == null || behind.getType() == Material.AIR || !behind.getType().isSolid()) {
                        return BlockCheck.MISSING_BEHIND_BLOCK;
                    }
                }
            }
            return BlockCheck.OK;
        }
    }
}
