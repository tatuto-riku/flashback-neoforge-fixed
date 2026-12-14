package dev.flashbackfix.compat;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Clears Simulated's connection-owned physics-staff state when the client changes servers. */
public final class SimulatedPhysicsStaffReplayCompat {

    private static final Logger LOGGER = LoggerFactory.getLogger("FlashbackNeoForgeFixed");
    private static final String SIMULATED_CLIENT =
            "dev.simulated_team.simulated.SimulatedClient";
    private static final String HANDLER_FIELD = "PHYSICS_STAFF_CLIENT_HANDLER";
    private static boolean loggedFailure;

    private SimulatedPhysicsStaffReplayCompat() {
    }

    /**
     * Simulated keeps remote drag sessions, lock state, and short-lived beams in a process-wide
     * singleton. Its own local reset does not clear those maps, so a session that was active when a
     * recording ended can be rendered in the next connection before that connection sends any
     * state. Clear the three rendering caches before restoring recorded updates, then
     * invoke its ordinary local reset for the held-item animation state.
     */
    public static void resetClientState() {
        try {
            Class<?> clientClass = Class.forName(SIMULATED_CLIENT, false,
                    SimulatedPhysicsStaffReplayCompat.class.getClassLoader());
            Field handlerField = clientClass.getDeclaredField(HANDLER_FIELD);
            handlerField.setAccessible(true);
            Object handler = handlerField.get(null);
            if (handler == null) {
                return;
            }

            for (String name : List.of("serverDragSessions", "beams", "locks")) {
                Field field = handler.getClass().getDeclaredField(name);
                field.setAccessible(true);
                if (field.get(handler) instanceof Map<?, ?> map) {
                    map.clear();
                }
            }

            Method reset = handler.getClass().getDeclaredMethod("reset");
            reset.setAccessible(true);
            reset.invoke(handler);
        } catch (ClassNotFoundException ignored) {
            // Simulated is optional.
        } catch (ReflectiveOperationException | RuntimeException exception) {
            if (!loggedFailure) {
                loggedFailure = true;
                LOGGER.warn("Could not reset Simulated physics-staff client state", exception);
            }
        }
    }
}
