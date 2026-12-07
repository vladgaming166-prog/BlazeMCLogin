package net.blazemc.login.auth;

import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Independent startup gates. Cracked authentication requires CORE + DATABASE +
 * AUTH. The premium bridge is optional and must never block ordinary login.
 */
public final class PluginReadiness {

    public enum Component {
        CORE,
        DATABASE,
        AUTH,
        PREMIUM_BRIDGE
    }

    public enum Status {
        STARTING,
        READY,
        UNAVAILABLE,
        FAILED
    }

    public static final long STARTUP_BUDGET_MS = 15_000L;

    private final long startedAt = System.currentTimeMillis();
    private final EnumMap<Component, Status> statuses = new EnumMap<>(Component.class);
    private final EnumMap<Component, String> details = new EnumMap<>(Component.class);
    private final CountDownLatch mandatory = new CountDownLatch(1);
    private final AtomicBoolean initializationFinished = new AtomicBoolean(false);
    private volatile String failedComponent;
    private volatile String failedDetail;

    public PluginReadiness() {
        for (Component component : Component.values()) {
            statuses.put(component, Status.STARTING);
        }
    }

    public long startedAt() {
        return startedAt;
    }

    public synchronized void markReady(Component component) {
        statuses.put(component, Status.READY);
        details.remove(component);
    }

    public synchronized void markUnavailable(Component component, String reason) {
        statuses.put(component, Status.UNAVAILABLE);
        details.put(component, reason == null ? "" : reason);
    }

    public synchronized void markFailed(Component component, String reason) {
        statuses.put(component, Status.FAILED);
        String detail = oneLine(reason);
        details.put(component, detail);
        this.failedComponent = component.name();
        this.failedDetail = detail;
    }

    static String oneLine(String reason) {
        if (reason == null || reason.isBlank()) {
            return "";
        }
        return reason.replace('\r', ' ').replace('\n', ' ').replaceAll(" +", " ").trim();
    }

    public synchronized void finishInitialization() {
        initializationFinished.set(true);
        mandatory.countDown();
    }

    public synchronized void markShutdown() {
        for (Component component : Component.values()) {
            if (statuses.get(component) != Status.READY) {
                statuses.put(component, Status.FAILED);
            }
        }
        markFailed(Component.AUTH, "plugin disabled");
        initializationFinished.set(true);
        mandatory.countDown();
    }

    public synchronized Status status(Component component) {
        return statuses.getOrDefault(component, Status.STARTING);
    }

    public synchronized String detail(Component component) {
        return details.getOrDefault(component, "");
    }

    public synchronized boolean mandatoryReady() {
        return statuses.get(Component.CORE) == Status.READY
                && statuses.get(Component.DATABASE) == Status.READY
                && statuses.get(Component.AUTH) == Status.READY;
    }

    public boolean premiumBridgeReady() {
        return status(Component.PREMIUM_BRIDGE) == Status.READY;
    }

    public boolean initializationFinished() {
        return initializationFinished.get();
    }

    public boolean stillStarting(long now) {
        return !initializationFinished.get() && now - startedAt < STARTUP_BUDGET_MS;
    }

    public long remainingBudgetMs(long now) {
        return Math.max(0L, STARTUP_BUDGET_MS - (now - startedAt));
    }

    public boolean awaitMandatory(long timeoutMs) {
        if (mandatoryReady()) {
            return true;
        }
        try {
            mandatory.await(Math.max(0L, timeoutMs), TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        return mandatoryReady();
    }

    public String failedComponent() {
        return failedComponent;
    }

    public String failedDetail() {
        return failedDetail;
    }

    public synchronized Map<Component, Status> snapshot() {
        return Map.copyOf(statuses);
    }

    public synchronized String diagnostic() {
        return "CORE=" + statuses.get(Component.CORE)
                + " DATABASE=" + statuses.get(Component.DATABASE)
                + " AUTH=" + statuses.get(Component.AUTH)
                + " BRIDGE=" + statuses.get(Component.PREMIUM_BRIDGE)
                + " mandatory=" + mandatoryReady()
                + " finished=" + initializationFinished.get()
                + (failedComponent == null ? "" : " failed=" + failedComponent + "/" + failedDetail);
    }

    /**
     * Exact fail-closed reason after the kick decision. Player text may stay
     * generic; console and last-init.log must name the component.
     */
    public String failClosedRejectReason() {
        if (!initializationFinished()) {
            return "startup-timeout";
        }
        if (status(Component.CORE) != Status.READY) {
            return "core-failed";
        }
        Status database = status(Component.DATABASE);
        if (database == Status.FAILED || database == Status.UNAVAILABLE || database != Status.READY) {
            return "database-unavailable";
        }
        if (status(Component.AUTH) != Status.READY) {
            return "auth-failed";
        }
        return "plugin-not-ready";
    }
}
