package dev.flashbackfix.compat;

import com.moulberry.flashback.record.ReplayExporter;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Moves the final zip operation off Minecraft's render thread. */
public final class ReplayExportCompat {

    private static final Logger LOGGER = LoggerFactory.getLogger("FlashbackNeoForgeFixed");

    private ReplayExportCompat() {
    }

    public static void exportAsync(Path recordFolder, Path outputFile, String replayName) {
        // A short-lived non-daemon thread keeps the JVM alive until an in-progress replay is safely
        // finalized, without retaining an idle executor that would prevent Minecraft from exiting.
        Thread thread = new Thread(() -> {
            try {
                ReplayExporter.export(recordFolder, outputFile, replayName);
            } catch (Throwable throwable) {
                LOGGER.error("Uncaught error while exporting replay {}", outputFile, throwable);
            }
        }, "Flashback Replay Export");
        thread.setDaemon(false);
        thread.start();
    }
}
