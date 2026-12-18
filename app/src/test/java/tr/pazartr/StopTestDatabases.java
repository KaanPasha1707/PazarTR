package tr.pazartr;

import org.junit.platform.launcher.LauncherSession;
import org.junit.platform.launcher.LauncherSessionListener;

/**
 * Stops the tests' temporary PostgreSQL servers when the test run ends (registered in
 * META-INF/services). A JVM shutdown hook is too late for the portable test runner: it closes
 * its class loader first, so the clean-up code could no longer be loaded.
 */
public final class StopTestDatabases implements LauncherSessionListener {

    @Override
    public void launcherSessionClosed(LauncherSession session) {
        TestDb.stopAll();
    }
}
