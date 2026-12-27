package com.aelion.plugins.signs.runtime;

import com.aelion.aero.api.AeroFleetService;
import com.aelion.aero.api.FleetGroupSnapshot;
import com.aelion.aero.api.FleetServerSnapshot;
import com.aelion.aero.api.FleetSnapshot;
import com.aelion.plugins.common.Placeholders;
import com.aelion.plugins.signs.config.ClickFeedbackConfig;
import com.aelion.plugins.signs.config.ForcefieldConfig;
import com.aelion.plugins.signs.config.ForcefieldShape;
import com.aelion.plugins.signs.config.MemberFilterSpec;
import com.aelion.plugins.signs.config.SignLayoutState;
import com.aelion.plugins.signs.config.SignsConfig;
import com.aelion.plugins.signs.model.ManagedSign;
import com.aelion.plugins.signs.platform.SignsPlatform;
import com.aelion.plugins.signs.store.SignStore;
import com.aelion.plugins.signs.util.Strings;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.logging.Logger;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

public final class SignWallService {

    public static final String PERMISSION_JOIN_FULL = "aelion.signs.join-full";

    static final long CLICK_COOLDOWN_MS = 750L;
    private static final long FLEET_EVENT_COALESCE_MS = 50L;
    private static final int MAX_PROXY_NAME_LENGTH = 64;
    private static final long RENDER_ERROR_LOG_INTERVAL_MS = 60_000L;
    private static final int COOLDOWN_SWEEP_THRESHOLD = 64;

    private final Logger logger;
    private final SignStore store;
    private final SignsPlatform platform;
    private final SignsTaskScheduler scheduler;
    private final SignWallVerifier verifier;

    private volatile SignsConfig config;
    private volatile AeroFleetService fleet;
    private volatile SignAssignmentEngine assignment;
    private volatile SignRenderer renderer;
    private SignsTaskScheduler.TaskHandle animationTask;
    private SignsTaskScheduler.TaskHandle fleetTask;
    private SignsTaskScheduler.TaskHandle forcefieldTask;
    private Consumer<FleetSnapshot> fleetListener;
    private volatile boolean bukkitFleetEventsActive;
    private volatile boolean localDraining;

    private final AtomicReference<FleetSnapshot> pendingFleetSnapshot = new AtomicReference<FleetSnapshot>();
    private final AtomicBoolean fleetUpdatePending = new AtomicBoolean(false);
    private final AtomicBoolean fleetUpdateUseCache = new AtomicBoolean(false);
    private volatile long lastFleetUpdateAtMs;

    private final Map<UUID, Long> forcefieldCooldown = new HashMap<UUID, Long>();
    private final Map<UUID, Long> clickCooldown = new HashMap<UUID, Long>();
    private final Map<UUID, Long> cooldownFeedbackAt = new HashMap<UUID, Long>();
    private final Map<String, Long> lastRenderErrorAt = new HashMap<String, Long>();

    public SignWallService(JavaPlugin plugin, SignStore store, SignsPlatform platform) {
        this(
                plugin.getLogger(),
                store,
                platform,
                new SignsTaskScheduler.BukkitSchedulerAdapter(plugin)
        );
    }

    public SignWallService(
            Logger logger,
            SignStore store,
            SignsPlatform platform,
            SignsTaskScheduler scheduler
    ) {
        this(logger, store, platform, scheduler, new SignWallVerifier(platform));
    }

    public SignWallService(
            Logger logger,
            SignStore store,
            SignsPlatform platform,
            SignsTaskScheduler scheduler,
            SignWallVerifier verifier
    ) {
        this.logger = logger == null ? Logger.getLogger(SignWallService.class.getName()) : logger;
        this.store = store;
        this.platform = platform;
        this.scheduler = scheduler;
        this.verifier = verifier == null ? new SignWallVerifier(platform) : verifier;
    }

    public void start(SignsConfig config, AeroFleetService fleet) {
        start(config, fleet, false);
    }

    public void start(SignsConfig config, AeroFleetService fleet, boolean bukkitFleetEventsActive) {
        detachFleetListener();
        stopTasks();
        this.config = config;
        this.fleet = fleet;
        this.bukkitFleetEventsActive = bukkitFleetEventsActive;
        this.localDraining = false;
        this.assignment = new SignAssignmentEngine(config);
        this.renderer = new SignRenderer(config, platform);
        forcefieldCooldown.clear();
        clickCooldown.clear();
        cooldownFeedbackAt.clear();
        lastRenderErrorAt.clear();
        fleetUpdatePending.set(false);
        pendingFleetSnapshot.set(null);
        fleetUpdateUseCache.set(false);
        lastFleetUpdateAtMs = 0L;

        if (!bukkitFleetEventsActive && fleet != null && config != null && config.enabled()) {
            attachFleetListener();
        }
        syncTaskLifecycle();
    }

    /**
     * Stops all periodic tasks and unsubscribes any direct {@link AeroFleetService} listener.
     */
    public void shutdown() {
        detachFleetListener();
        stopTasks();
        fleetUpdatePending.set(false);
        pendingFleetSnapshot.set(null);
        fleetUpdateUseCache.set(false);
    }

    private void attachFleetListener() {
        if (fleet == null || fleetListener != null) {
            return;
        }
        Consumer<FleetSnapshot> listener = new Consumer<FleetSnapshot>() {
            @Override
            public void accept(final FleetSnapshot snapshot) {
                SignsConfig cfg = config;
                if (cfg == null || !cfg.enabled() || store.isEmpty()) {
                    return;
                }
                scheduleCoalescedFleetUpdate(snapshot);
            }
        };
        fleetListener = listener;
        fleet.addFleetListener(listener);
    }

    private void detachFleetListener() {
        if (fleet != null && fleetListener != null) {
            fleet.removeFleetListener(fleetListener);
        }
        fleetListener = null;
    }

    private void scheduleCoalescedFleetUpdate(FleetSnapshot snapshot) {
        if (snapshot != null) {
            pendingFleetSnapshot.set(snapshot);
            fleetUpdateUseCache.set(false);
        } else if (pendingFleetSnapshot.get() == null) {
            fleetUpdateUseCache.set(true);
        }
        if (!fleetUpdatePending.compareAndSet(false, true)) {
            return;
        }
        boolean scheduled = scheduler.runSync(new Runnable() {
            @Override
            public void run() {
                drainCoalescedFleetUpdate();
            }
        });
        if (!scheduled) {
            fleetUpdatePending.set(false);
            pendingFleetSnapshot.set(null);
            fleetUpdateUseCache.set(false);
        }
    }

    private void drainCoalescedFleetUpdate() {
        fleetUpdatePending.set(false);
        FleetSnapshot latest = pendingFleetSnapshot.getAndSet(null);
        boolean useCache = fleetUpdateUseCache.getAndSet(false);
        SignsConfig cfg = this.config;
        if (cfg == null || !cfg.enabled() || store.isEmpty()) {
            return;
        }
        lastFleetUpdateAtMs = System.currentTimeMillis();
        if (latest != null) {
            reassignAndRender(latest.groups());
        } else if (useCache) {
            reassignAndRender();
        }
    }

    /**
     * Called on the primary thread whenever Aero pushes a changed fleet snapshot
     * (via {@code AeroFleetUpdateEvent} or the {@link AeroFleetService} listener fallback).
     * Coalesces rapid bursts so an event storm can never stall the main thread.
     */
    public void onFleetUpdate(FleetSnapshot snapshot) {
        SignsConfig cfg = this.config;
        if (cfg == null || !cfg.enabled() || store.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        if (fleetUpdatePending.get()
                || (lastFleetUpdateAtMs > 0L && now - lastFleetUpdateAtMs < FLEET_EVENT_COALESCE_MS)) {
            scheduleCoalescedFleetUpdate(snapshot);
            return;
        }
        lastFleetUpdateAtMs = now;
        if (snapshot != null) {
            reassignAndRender(snapshot.groups());
        } else {
            reassignAndRender();
        }
    }

    /**
     * Called on the primary thread whenever Aero fires {@code AeroDrainEvent}.
     */
    public void onDrainEvent(boolean draining) {
        this.localDraining = draining;
        SignsConfig cfg = this.config;
        if (cfg == null || !cfg.enabled() || store.isEmpty()) {
            return;
        }
        reassignAndRender();
    }

    public boolean isLocalDraining() {
        return localDraining;
    }

    public boolean isEventDriven() {
        return bukkitFleetEventsActive || fleetListener != null;
    }

    /**
     * Zero-sign inert mode: periodic tasks ONLY run while enabled AND at least one sign exists.
     * When signs drop to 0, all periodic tasks are cancelled automatically; when the first sign
     * is bound, tasks start cleanly without requiring a restart or reload.
     */
    public void syncTaskLifecycle() {
        if (config == null || !config.enabled() || store.isEmpty() || !scheduler.isEnabled()) {
            stopTasks();
            return;
        }
        if (isTasksRunning()) {
            return;
        }

        long animTicks = Math.max(1L, config.animation().tickMs() / 50L);
        animationTask = scheduler.runTimer(new Runnable() {
            @Override
            public void run() {
                if (store.isEmpty()) {
                    stopTasks();
                    return;
                }
                renderer.tickAnimation();
                for (ManagedSign sign : store.all()) {
                    paintSign(sign, true);
                }
            }
        }, animTicks, animTicks);

        // Read Aero's volatile FleetSnapshotCache directly on the main thread — never call
        // fleet.refresh() here, because Aero already refreshes its snapshot cache in the background.
        long fleetTicks = Math.max(1L, config.fleetPollMs() / 50L);
        fleetTask = scheduler.runTimer(new Runnable() {
            @Override
            public void run() {
                if (store.isEmpty()) {
                    stopTasks();
                    return;
                }
                reassignAndRender();
            }
        }, fleetTicks, fleetTicks);

        if (config.forcefield().enabled()) {
            long interval = Math.max(1L, config.forcefield().checkIntervalTicks());
            forcefieldTask = scheduler.runTimer(new Runnable() {
                @Override
                public void run() {
                    if (store.isEmpty()) {
                        stopTasks();
                        return;
                    }
                    applyForcefield();
                }
            }, interval, interval);
        }
    }

    public boolean isTasksRunning() {
        return animationTask != null || fleetTask != null || forcefieldTask != null;
    }

    public void stopTasks() {
        if (animationTask != null) {
            animationTask.cancel();
            animationTask = null;
        }
        if (fleetTask != null) {
            fleetTask.cancel();
            fleetTask = null;
        }
        if (forcefieldTask != null) {
            forcefieldTask.cancel();
            forcefieldTask = null;
        }
    }

    /**
     * Call whenever signs are added, removed, or have their layout modified.
     */
    public void onSignsChanged() {
        pruneSignState();
        syncTaskLifecycle();
        if (!store.isEmpty()) {
            reassignAndRender();
        }
    }

    public void invalidateSign(String signKey) {
        if (renderer != null) {
            renderer.invalidate(signKey);
        }
    }

    public void onChunkLoad(String worldName, int chunkX, int chunkZ) {
        SignRenderer currentRenderer = this.renderer;
        if (currentRenderer == null || worldName == null || store.isEmpty()) {
            return;
        }
        List<ManagedSign> chunkSigns = store.inChunk(worldName, chunkX, chunkZ);
        if (chunkSigns.isEmpty()) {
            return;
        }
        for (ManagedSign sign : chunkSigns) {
            currentRenderer.invalidate(sign.key());
            paintSign(sign, false);
        }
    }

    public void onPlayerQuit(UUID playerId) {
        if (playerId == null) {
            return;
        }
        forcefieldCooldown.remove(playerId);
        clickCooldown.remove(playerId);
        cooldownFeedbackAt.remove(playerId);
    }

    /**
     * Persist {@link SignStore} off the main thread when the scheduler is active, falling back
     * to synchronous save if the plugin is disabling or in unit tests.
     */
    public void saveStoreAsync() {
        store.saveAsync(scheduler);
    }

    public boolean scheduleSyncIfEnabled(Runnable task) {
        return scheduler.runSync(task);
    }

    public SignsConfig config() {
        return config;
    }

    public Set<String> availableLayoutNames() {
        return config == null
                ? Collections.singleton(SignsConfig.DEFAULT_LAYOUT)
                : config.templateNames();
    }

    public List<String> availableGroupNames() {
        Set<String> names = new TreeSet<String>();
        if (fleet != null) {
            for (FleetGroupSnapshot group : fleet.listGroups()) {
                if (!Strings.isBlank(group.name())) {
                    names.add(group.name());
                }
            }
        }
        return new ArrayList<String>(names);
    }

    public void reassignAndRender() {
        if (fleet == null || assignment == null || renderer == null || store.isEmpty()) {
            return;
        }
        reassignAndRender(fleet.listGroups());
    }

    public void reassignAndRender(List<FleetGroupSnapshot> groups) {
        if (assignment == null || renderer == null || store.isEmpty()) {
            return;
        }
        assignment.reassign(store.all(), groups);
        for (ManagedSign sign : store.all()) {
            paintSign(sign, false);
        }
    }

    /**
     * Runs wall health verification across all stored signs and optionally prunes broken/orphan entries.
     */
    public SignWallVerifier.Report verify(boolean prune) {
        SignWallVerifier.Report report = verifier.verify(store, fleet, prune);
        if (prune && report.prunedCount() > 0) {
            onSignsChanged();
        }
        return report;
    }

    private void paintSign(ManagedSign sign, boolean animationFrame) {
        try {
            boolean ok = animationFrame ? renderer.renderAnimationFrame(sign) : renderer.render(sign);
            if (!ok) {
                logRenderFailure(sign.key(), "Sign tile update failed at " + sign.key());
            }
        } catch (RuntimeException ex) {
            logRenderFailure(sign.key(), "Sign render failed at " + sign.key() + ": " + ex.getMessage());
        }
    }

    private void logRenderFailure(String signKey, String message) {
        long now = System.currentTimeMillis();
        Long last = lastRenderErrorAt.get(signKey);
        if (last != null && now - last < RENDER_ERROR_LOG_INTERVAL_MS) {
            return;
        }
        lastRenderErrorAt.put(signKey, Long.valueOf(now));
        logger.warning(message);
    }

    private void pruneSignState() {
        Set<String> activeKeys = new HashSet<String>();
        for (ManagedSign sign : store.all()) {
            activeKeys.add(sign.key());
        }
        if (renderer != null) {
            renderer.pruneToKeys(activeKeys);
        }
        Iterator<String> it = lastRenderErrorAt.keySet().iterator();
        while (it.hasNext()) {
            if (!activeKeys.contains(it.next())) {
                it.remove();
            }
        }
    }

    public boolean tryConnect(Player player, ManagedSign sign) {
        if (player == null || sign == null) {
            return false;
        }
        return handleClick(
                player.getUniqueId(),
                player.hasPermission(PERMISSION_JOIN_FULL),
                sign,
                System.currentTimeMillis()
        ).isConnected();
    }

    /**
     * Handles a player clicking a managed sign: enforces cooldown, VIP full-join bypass,
     * blocks draining/ingame/offline servers, connects via Aero, and sends configured
     * ActionBar + Sound feedback.
     */
    public SignClickOutcome handlePlayerClick(Player player, ManagedSign sign) {
        if (player == null || sign == null) {
            return SignClickOutcome.DENIED;
        }
        long nowMs = System.currentTimeMillis();
        SignClickOutcome outcome = handleClick(
                player.getUniqueId(),
                player.hasPermission(PERMISSION_JOIN_FULL),
                sign,
                nowMs
        );
        if (outcome != SignClickOutcome.COOLDOWN || shouldSendCooldownFeedback(player.getUniqueId(), nowMs)) {
            sendClickFeedback(player, sign, outcome);
        }
        return outcome;
    }

    /**
     * Pure click evaluation (cooldown + state checks + VIP full-join + Aero connect) without
     * requiring a live Bukkit {@link Player}.
     */
    SignClickOutcome handleClick(UUID playerId, boolean hasVipJoinFull, ManagedSign sign, long nowMs) {
        if (isClickOnCooldown(playerId, nowMs)) {
            return SignClickOutcome.COOLDOWN;
        }
        return evaluateConnect(playerId, hasVipJoinFull, sign);
    }

    private SignClickOutcome evaluateConnect(UUID playerId, boolean hasVipJoinFull, ManagedSign sign) {
        if (playerId == null || sign == null) {
            return SignClickOutcome.DENIED;
        }
        SignLayoutState state = SignLayoutState.fromConfigKey(sign.wallState());
        if (state == SignLayoutState.DRAINING) {
            return SignClickOutcome.DRAINING;
        }
        if (state == SignLayoutState.INGAME) {
            return SignClickOutcome.INGAME;
        }
        if (state == SignLayoutState.OFFLINE
                || state == SignLayoutState.STARTING
                || state == SignLayoutState.SEARCHING) {
            return SignClickOutcome.DENIED;
        }
        AeroFleetService currentFleet = this.fleet;
        String proxyName = sign.assignedProxyName();
        if (currentFleet == null || !isValidProxyName(proxyName)) {
            return SignClickOutcome.DENIED;
        }
        if (!isAssignedMemberAllowedForSign(currentFleet, sign, proxyName)) {
            return SignClickOutcome.DENIED;
        }
        if (state == SignLayoutState.FULL) {
            SignsConfig cfg = this.config;
            if (cfg == null || !cfg.vipJoinFull() || !hasVipJoinFull) {
                return SignClickOutcome.FULL;
            }
            if (!sign.assignedJoinable() && !isCapacityFull(sign)) {
                return SignClickOutcome.DENIED;
            }
            return currentFleet.connectPlayer(playerId, proxyName)
                    ? SignClickOutcome.CONNECTING_VIP
                    : SignClickOutcome.DENIED;
        }
        if (!sign.assignedJoinable()) {
            return SignClickOutcome.DENIED;
        }
        return currentFleet.connectPlayer(playerId, proxyName)
                ? SignClickOutcome.CONNECTING
                : SignClickOutcome.DENIED;
    }

    static boolean isCapacityFull(ManagedSign sign) {
        return sign != null && sign.assignedMax() > 0 && sign.assignedOnline() >= sign.assignedMax();
    }

    static boolean isValidProxyName(String proxyName) {
        if (Strings.isBlank(proxyName)) {
            return false;
        }
        String trimmed = proxyName.trim();
        if (trimmed.length() > MAX_PROXY_NAME_LENGTH || !trimmed.equals(proxyName)) {
            return false;
        }
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9')
                    || c == '-'
                    || c == '_'
                    || c == '.';
            if (!ok) {
                return false;
            }
        }
        return !trimmed.contains("..");
    }

    private static boolean isAssignedMemberAllowedForSign(
            AeroFleetService currentFleet,
            ManagedSign sign,
            String proxyName
    ) {
        List<FleetGroupSnapshot> groups = currentFleet.listGroups();
        if (groups == null || groups.isEmpty()) {
            return true;
        }
        Map<String, FleetGroupSnapshot> exact = new HashMap<String, FleetGroupSnapshot>();
        Map<String, FleetGroupSnapshot> lower = new HashMap<String, FleetGroupSnapshot>();
        Set<String> ambiguous = new HashSet<String>();
        for (FleetGroupSnapshot g : groups) {
            if (g == null || Strings.isBlank(g.name())) {
                continue;
            }
            if (!exact.containsKey(g.name())) {
                exact.put(g.name(), g);
            }
            String lc = g.name().toLowerCase(Locale.ROOT);
            FleetGroupSnapshot prev = lower.get(lc);
            if (prev == null) {
                lower.put(lc, g);
            } else if (!g.name().equals(prev.name())) {
                ambiguous.add(lc);
            }
        }
        FleetGroupSnapshot targetGroup = SignAssignmentEngine.resolveGroup(
                sign.targetGroup(),
                exact,
                lower,
                ambiguous
        );
        if (targetGroup == null || targetGroup.members() == null) {
            return false;
        }
        String expectedServerId = sign.assignedServerId();
        for (FleetServerSnapshot member : targetGroup.members()) {
            if (member == null) {
                continue;
            }
            if (!proxyName.equals(member.proxyName())) {
                continue;
            }
            if (expectedServerId != null && !expectedServerId.equals(member.id())) {
                continue;
            }
            if (!SignAssignmentEngine.matchesMemberGroup(member, sign.targetGroup())) {
                continue;
            }
            return true;
        }
        return false;
    }

    private boolean shouldSendCooldownFeedback(UUID playerId, long nowMs) {
        if (playerId == null) {
            return false;
        }
        if (cooldownFeedbackAt.size() > COOLDOWN_SWEEP_THRESHOLD) {
            sweepExpired(cooldownFeedbackAt, nowMs, CLICK_COOLDOWN_MS);
        }
        Long last = cooldownFeedbackAt.get(playerId);
        if (last != null && nowMs - last.longValue() < CLICK_COOLDOWN_MS) {
            return false;
        }
        cooldownFeedbackAt.put(playerId, Long.valueOf(nowMs));
        return true;
    }

    void sendClickFeedback(Player player, ManagedSign sign, SignClickOutcome outcome) {
        if (player == null || sign == null || outcome == null) {
            return;
        }
        ClickFeedbackConfig feedback = config == null ? ClickFeedbackConfig.defaults() : config.clickFeedback();
        if (!feedback.enabled()) {
            return;
        }
        ClickFeedbackConfig.Entry entry = feedbackEntry(feedback, outcome);
        if (feedback.actionBarEnabled() && !Strings.isBlank(entry.message())) {
            platform.sendActionBar(player, formatClickMessage(entry.message(), sign, platform));
        }
        if (feedback.soundEnabled() && !Strings.isBlank(entry.sound()) && entry.volume() > 0.0f) {
            platform.playSound(player, entry.sound(), entry.volume(), entry.pitch());
        }
    }

    static ClickFeedbackConfig.Entry feedbackEntry(ClickFeedbackConfig feedback, SignClickOutcome outcome) {
        switch (outcome) {
            case CONNECTING:
                return feedback.connecting();
            case CONNECTING_VIP:
                return feedback.connectingVip();
            case FULL:
                return feedback.full();
            case DRAINING:
                return feedback.draining();
            case INGAME:
                return feedback.ingame();
            case COOLDOWN:
                return feedback.cooldown();
            case DENIED:
            default:
                return feedback.denied();
        }
    }

    static String formatClickMessage(String template, ManagedSign sign) {
        return formatClickMessage(template, sign, null);
    }

    static String formatClickMessage(String template, ManagedSign sign, SignsPlatform platform) {
        Map<String, String> values = new HashMap<String, String>();
        values.put("name", escapeText(platform, sign.assignedDisplayName() == null ? sign.targetGroup() : sign.assignedDisplayName()));
        values.put("group", escapeText(platform, sign.targetGroup()));
        values.put("online", String.valueOf(sign.assignedOnline()));
        values.put("max", String.valueOf(sign.assignedMax()));
        values.put("status", escapeText(platform, sign.wallState() == null ? "searching" : sign.wallState()));
        values.put("state", escapeText(platform, sign.assignedCustomState() == null
                ? (sign.wallState() == null ? "searching" : sign.wallState())
                : sign.assignedCustomState()));
        values.put("custom_state", escapeText(platform, sign.assignedCustomState() == null ? "" : sign.assignedCustomState()));
        values.put("motd", escapeText(platform, sign.assignedMotd() == null ? "" : sign.assignedMotd()));
        return Placeholders.apply(template, values);
    }

    private static String escapeText(SignsPlatform platform, String raw) {
        if (raw == null) {
            return "";
        }
        return platform == null ? raw : platform.escapeUntrustedText(raw);
    }

    /**
     * Checks and updates per-player sign click cooldown (evicted on quit and on expiry sweep).
     *
     * @return {@code true} if the click is rate-limited and should be ignored
     */
    public boolean isClickOnCooldown(UUID playerId, long nowMs) {
        if (playerId == null) {
            return false;
        }
        if (clickCooldown.size() > COOLDOWN_SWEEP_THRESHOLD) {
            sweepExpired(clickCooldown, nowMs, CLICK_COOLDOWN_MS);
        }
        Long last = clickCooldown.get(playerId);
        if (last != null && nowMs - last < CLICK_COOLDOWN_MS) {
            return true;
        }
        clickCooldown.put(playerId, Long.valueOf(nowMs));
        return false;
    }

    int forcefieldCooldownSize() {
        return forcefieldCooldown.size();
    }

    int clickCooldownSize() {
        return clickCooldown.size();
    }

    /**
     * Records a forcefield push timestamp and evicts expired entries when the map grows.
     * Package-private for unit tests.
     */
    boolean checkAndRecordForcefieldCooldown(UUID playerId, long nowMs, long cooldownMs) {
        if (forcefieldCooldown.size() > COOLDOWN_SWEEP_THRESHOLD) {
            sweepExpired(forcefieldCooldown, nowMs, cooldownMs);
        }
        Long last = forcefieldCooldown.get(playerId);
        if (last != null && nowMs - last < cooldownMs) {
            return false;
        }
        forcefieldCooldown.put(playerId, Long.valueOf(nowMs));
        return true;
    }

    private static void sweepExpired(Map<UUID, Long> map, long nowMs, long ttlMs) {
        long effectiveTtl = Math.max(1000L, ttlMs);
        Iterator<Map.Entry<UUID, Long>> it = map.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Long> entry = it.next();
            if (nowMs - entry.getValue().longValue() >= effectiveTtl) {
                it.remove();
            }
        }
    }

    /**
     * Dump fleet / filter debug lines for {@code /aesign debug}.
     */
    public List<String> debugLines(String groupFilter) {
        List<String> lines = new ArrayList<String>();
        if (fleet == null) {
            lines.add("&cFleet service unavailable");
            return lines;
        }
        if (!fleet.isConfigured()) {
            lines.add("&eAero panel not configured");
        }
        String want = groupFilter == null ? null : groupFilter.toLowerCase(Locale.ROOT);
        int groups = 0;
        for (FleetGroupSnapshot group : fleet.listGroups()) {
            groups++;
            if (want != null && (group.name() == null || !group.name().toLowerCase(Locale.ROOT).equals(want))) {
                continue;
            }
            lines.add("&6Group &f" + escapeText(platform, group.name())
                    + " &7live=&f" + escapeText(platform, group.liveStatus())
                    + " &7players=&f" + group.currentPlayers() + "/" + group.maxPlayers()
                    + " &7members=&f" + group.memberCount());
            MemberFilterSpec filter = config == null
                    ? MemberFilterSpec.empty()
                    : config.memberFilterFor(group.name());
            for (FleetServerSnapshot m : group.members()) {
                String explain = filter.explain(m);
                lines.add("  &7- &f" + escapeText(platform, m.name())
                        + " &7id=&f" + escapeText(platform, m.id())
                        + " &7live=&f" + escapeText(platform, m.liveStatus())
                        + " &7state=&f" + (m.customState() == null ? "-" : escapeText(platform, m.customState()))
                        + " &7joinable=&f" + m.joinable()
                        + " &7players=&f" + m.currentPlayers() + "/" + m.maxPlayers()
                        + " &7motd=&f" + (m.motd() == null ? "(none)" : escapeText(platform, m.motd()))
                        + " &7filter=&f" + escapeText(platform, explain));
            }
        }
        if (want != null && lines.size() <= (fleet.isConfigured() ? 0 : 1)) {
            lines.add("&cNo group named &e" + escapeText(platform, groupFilter));
        } else if (groups == 0) {
            lines.add("&eNo groups from Aero (cache empty?)");
        }
        lines.add("&7Managed signs: &f" + store.size()
                + " &7(tasks=" + (isTasksRunning() ? "active" : "inert")
                + ", events=" + (isEventDriven() ? "on" : "off")
                + ", fallback=" + (config == null ? SignsConfig.DEFAULT_FLEET_FALLBACK_POLL_MS : config.fleetPollMs()) + "ms)");
        for (ManagedSign sign : store.all()) {
            if (want != null && !sign.targetGroup().toLowerCase(Locale.ROOT).equals(want)) {
                continue;
            }
            lines.add("  &7sign &f" + escapeText(platform, sign.key())
                    + " &7group=&f" + escapeText(platform, sign.targetGroup())
                    + " &7layout=&f" + escapeText(platform, sign.layoutName() == null ? SignsConfig.DEFAULT_LAYOUT : sign.layoutName())
                    + " &7state=&f" + escapeText(platform, sign.wallState())
                    + " &7assigned=&f" + (sign.assignedServerId() == null ? "-" : escapeText(platform, sign.assignedDisplayName()))
                    + " &7joinable=&f" + sign.assignedJoinable());
        }
        return lines;
    }

    private void applyForcefield() {
        if (config == null || !config.forcefield().enabled()) {
            return;
        }
        ForcefieldConfig ff = config.forcefield();
        double radius = Math.max(0.1, ff.radius());
        double height = Math.max(0.1, ff.height());
        String bypass = ff.bypassPermission();
        long now = System.currentTimeMillis();
        if (!forcefieldCooldown.isEmpty()) {
            sweepExpired(forcefieldCooldown, now, ff.cooldownMs());
        }

        for (ManagedSign sign : store.all()) {
            SignLayoutState state = SignLayoutState.fromConfigKey(sign.wallState());
            if (!ff.applyWhen().contains(state)) {
                continue;
            }
            Location loc = sign.location();
            if (loc == null || loc.getWorld() == null) {
                continue;
            }
            Location center = loc.clone().add(0.5, 0.5 + ff.yOffset(), 0.5);
            for (Player player : loc.getWorld().getPlayers()) {
                if ((!Strings.isBlank(bypass) && player.hasPermission(bypass))
                        || player.hasPermission("aelion.signs.knockback.bypass")) {
                    continue;
                }
                if (!inside(player.getLocation(), center, ff.shape(), radius, height)) {
                    continue;
                }
                if (!checkAndRecordForcefieldCooldown(player.getUniqueId(), now, ff.cooldownMs())) {
                    continue;
                }

                Vector push = player.getLocation().toVector().subtract(center.toVector());
                if (push.lengthSquared() < 1.0E-4) {
                    push = player.getLocation().getDirection().multiply(-1);
                }
                push = push.normalize().multiply(ff.strength()).setY(ff.verticalStrength());
                player.setVelocity(push);

                if (ff.particlesEnabled()) {
                    platform.spawnForcefieldParticles(player.getLocation(), ff.particleType(), ff.particleCount());
                }
                playSound(player.getLocation(), ff);
            }
        }
    }

    private static boolean inside(
            Location playerLoc,
            Location center,
            ForcefieldShape shape,
            double radius,
            double height
    ) {
        if (playerLoc.getWorld() != center.getWorld()) {
            return false;
        }
        if (shape == ForcefieldShape.BOX) {
            return Math.abs(playerLoc.getX() - center.getX()) <= radius
                    && Math.abs(playerLoc.getZ() - center.getZ()) <= radius
                    && Math.abs(playerLoc.getY() - center.getY()) <= height;
        }
        return playerLoc.distanceSquared(center) <= radius * radius;
    }

    private void playSound(Location location, ForcefieldConfig ff) {
        if (!ff.soundEnabled() || Strings.isBlank(ff.soundType())) {
            return;
        }
        platform.playSound(location, ff.soundType(), ff.soundVolume(), ff.soundPitch());
    }
}
