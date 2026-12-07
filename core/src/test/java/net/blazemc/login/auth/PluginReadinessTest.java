package net.blazemc.login.auth;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PluginReadinessTest {

    @Test
    void crackedAuthDoesNotRequirePremiumBridge() {
        PluginReadiness readiness = new PluginReadiness();
        readiness.markReady(PluginReadiness.Component.CORE);
        readiness.markReady(PluginReadiness.Component.DATABASE);
        readiness.markReady(PluginReadiness.Component.AUTH);
        readiness.markUnavailable(PluginReadiness.Component.PREMIUM_BRIDGE, "no hmac secret");
        readiness.finishInitialization();
        assertThat(readiness.mandatoryReady()).isTrue();
        assertThat(readiness.premiumBridgeReady()).isFalse();
        assertThat(readiness.stillStarting(System.currentTimeMillis())).isFalse();
        assertThat(readiness.diagnostic()).contains("BRIDGE=UNAVAILABLE");
    }

    @Test
    void premiumReadyWhenBridgeAndDatabaseAreReady() {
        PluginReadiness readiness = mandatoryReady();
        readiness.markReady(PluginReadiness.Component.PREMIUM_BRIDGE);
        readiness.finishInitialization();
        assertThat(readiness.mandatoryReady()).isTrue();
        assertThat(readiness.premiumBridgeReady()).isTrue();
    }

    @Test
    void databaseFailureBlocksAllAuthentication() {
        PluginReadiness readiness = new PluginReadiness();
        readiness.markReady(PluginReadiness.Component.CORE);
        readiness.markFailed(PluginReadiness.Component.DATABASE, "connection refused");
        readiness.markFailed(PluginReadiness.Component.AUTH, "database unavailable");
        readiness.markUnavailable(PluginReadiness.Component.PREMIUM_BRIDGE, "not started");
        readiness.finishInitialization();
        assertThat(readiness.mandatoryReady()).isFalse();
        assertThat(readiness.awaitMandatory(50)).isFalse();
        assertThat(readiness.failedComponent()).isEqualTo("AUTH");
        assertThat(readiness.status(PluginReadiness.Component.DATABASE))
                .isEqualTo(PluginReadiness.Status.FAILED);
        assertThat(readiness.failClosedRejectReason()).isEqualTo("database-unavailable");
    }

    @Test
    void startingDatabaseAfterFinishIsDatabaseUnavailable() {
        PluginReadiness readiness = new PluginReadiness();
        readiness.markReady(PluginReadiness.Component.CORE);
        assertThat(readiness.failClosedRejectReason()).isEqualTo("startup-timeout");
        readiness.finishInitialization();
        assertThat(readiness.failClosedRejectReason()).isEqualTo("database-unavailable");
    }

    @Test
    void coreFailureIsNotLabeledDatabaseUnavailable() {
        PluginReadiness readiness = new PluginReadiness();
        readiness.markFailed(PluginReadiness.Component.CORE, "bad yaml");
        readiness.finishInitialization();
        assertThat(readiness.failClosedRejectReason()).isEqualTo("core-failed");
        assertThat(readiness.mandatoryReady()).isFalse();
    }

    @Test
    void yamlFailureKeepsFilenameLineAndColumnOnOneDiagnosticLine() {
        PluginReadiness readiness = new PluginReadiness();
        readiness.markFailed(
                PluginReadiness.Component.CORE,
                "Invalid YAML in config.yml at line 32, column 20: mapping values are not allowed here\nin 'reader', line 32"
        );
        readiness.finishInitialization();
        assertThat(readiness.failedDetail())
                .startsWith("Invalid YAML in config.yml at line 32, column 20")
                .doesNotContain("\n");
        assertThat(readiness.diagnostic()).doesNotContain("\n");
        assertThat(readiness.failClosedRejectReason()).isEqualTo("core-failed");
    }

    @Test
    void authFailureWithReadyDatabaseIsAuthFailed() {
        PluginReadiness readiness = new PluginReadiness();
        readiness.markReady(PluginReadiness.Component.CORE);
        readiness.markReady(PluginReadiness.Component.DATABASE);
        readiness.markFailed(PluginReadiness.Component.AUTH, "ip hmac too short");
        readiness.finishInitialization();
        assertThat(readiness.failClosedRejectReason()).isEqualTo("auth-failed");
        assertThat(readiness.mandatoryReady()).isFalse();
    }

    @Test
    void delayedDatabaseInitUnblocksWaitersWithoutGrantingAuthEarly() {
        PluginReadiness readiness = new PluginReadiness();
        readiness.markReady(PluginReadiness.Component.CORE);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<Boolean> waiter = pool.submit(() -> readiness.awaitMandatory(2_000));
            assertThat(readiness.mandatoryReady()).isFalse();
            readiness.markReady(PluginReadiness.Component.DATABASE);
            readiness.markReady(PluginReadiness.Component.AUTH);
            readiness.finishInitialization();
            assertThat(waiter.get(2, TimeUnit.SECONDS)).isTrue();
            assertThat(readiness.mandatoryReady()).isTrue();
        } catch (Exception ex) {
            throw new AssertionError(ex);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void missingOptionalDependenciesDoNotBlockMandatoryReady() {
        PluginReadiness readiness = mandatoryReady();
        readiness.markUnavailable(PluginReadiness.Component.PREMIUM_BRIDGE, "velocity not installed");
        readiness.finishInitialization();
        assertThat(readiness.mandatoryReady()).isTrue();
        assertThat(readiness.status(PluginReadiness.Component.PREMIUM_BRIDGE))
                .isEqualTo(PluginReadiness.Status.UNAVAILABLE);
    }

    @Test
    void simultaneousWaitersAllObserveTheSameReadyState() throws Exception {
        PluginReadiness readiness = new PluginReadiness();
        readiness.markReady(PluginReadiness.Component.CORE);
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(threads);
        AtomicInteger readyCount = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.countDown();
                    if (readiness.awaitMandatory(2_000)) {
                        readyCount.incrementAndGet();
                    }
                }));
            }
            assertThat(start.await(1, TimeUnit.SECONDS)).isTrue();
            readiness.markReady(PluginReadiness.Component.DATABASE);
            readiness.markReady(PluginReadiness.Component.AUTH);
            readiness.finishInitialization();
            for (Future<?> future : futures) {
                future.get(2, TimeUnit.SECONDS);
            }
            assertThat(readyCount.get()).isEqualTo(threads);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void shutdownNeverLeavesPluginPermanentlyStarting() {
        PluginReadiness readiness = mandatoryReady();
        readiness.finishInitialization();
        readiness.markShutdown();
        assertThat(readiness.initializationFinished()).isTrue();
        assertThat(readiness.mandatoryReady()).isFalse();
        assertThat(readiness.stillStarting(System.currentTimeMillis())).isFalse();
    }

    @Test
    void successfulInitClearsPluginNotReadyPermanently() {
        PluginReadiness readiness = mandatoryReady();
        readiness.markUnavailable(PluginReadiness.Component.PREMIUM_BRIDGE, "waiting for first hmac");
        readiness.finishInitialization();
        assertThat(readiness.awaitMandatory(1)).isTrue();
        assertThat(readiness.stillStarting(System.currentTimeMillis() + 60_000L)).isFalse();
        assertThat(readiness.diagnostic()).contains("mandatory=true");
        assertThat(readiness.diagnostic()).contains("finished=true");
    }

    private static PluginReadiness mandatoryReady() {
        PluginReadiness readiness = new PluginReadiness();
        readiness.markReady(PluginReadiness.Component.CORE);
        readiness.markReady(PluginReadiness.Component.DATABASE);
        readiness.markReady(PluginReadiness.Component.AUTH);
        return readiness;
    }
}
