package dev.flashbackfix.compat;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Defines payloads whose authoritative value belongs to the current replay connection. */
public final class ReplayPayloadPolicy {

    private static final Logger LOGGER = LoggerFactory.getLogger("FlashbackNeoForgeFixed");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CONFIG_PATH =
            FMLPaths.CONFIGDIR.get().resolve("flashback_neoforge_fixed.json");

    private static final Set<ResourceLocation> MOD_RECORDING_EXCLUSIONS =
            ConcurrentHashMap.newKeySet();
    private static volatile Set<ResourceLocation> configuredRecordingExclusions = Set.of();

    private static final Set<ResourceLocation> CONNECTION_SCOPED = Set.of(
            // The replay server has no copy of the recorded player's Cobblemon storage. Reusing its
            // UUID makes ClientStorageManager select a store that was never synchronized and throws
            // asynchronously on the render thread. Pokemon entities carry their own visible state;
            // the viewer's party selection is neither required nor valid during playback.
            id("cobblemon", "set_party_reference"),
            id("rctmod", "player_state"),
            id("rctmod", "trainer_manager"),
            id("rctmod", "file_download"));

    /**
     * One-shot client UI responses are effects of the original player's interaction, not replay
     * state. Replaying one can open a screen (or a confirmation dialog) when the viewer seeks past
     * the packet. Keep the complete known Sable Cleanup clientbound UI protocol here rather than
     * excluding its namespace, so a future persistent-state packet is not silently discarded.
     */
    private static final Set<ResourceLocation> TRANSIENT_CLIENT_EFFECTS = Set.of(
            // WorldEditCUI asks context.player() for the side before handling selection overlays.
            // During replay login the viewer may not exist yet, even for a PLAY payload.
            // Actual edits arrive separately as ordinary block and chunk updates.
            id("worldedit", "cui"),
            // Cobblemon closes this radial interaction menu entirely on the original client. The
            // close event therefore has no matching server packet to record; replaying the open
            // response would leave the viewer trapped in the menu for the rest of playback.
            id("cobblemon", "interact_pokemon_ui"),
            // Loconautics' mount response switches the physical client's key bindings into train
            // control mode. Replaying it steals WASD from Flashback's free camera even though the
            // replay viewer never initiated that interaction. The station prompt is the matching
            // short-lived HUD effect and likewise carries no persistent train state.
            id("loconautics", "analog_controller_mount"),
            id("loconautics", "analog_controller_station_prompt"),
            // Sable sends this to the joining/respawning player only, to pin them to a sub-level
            // until it loads. Delivered during playback it freezes Flashback's free camera instead:
            // LocalPlayer.tick is skipped (no movement, mouse look still works) and the viewer is
            // then teleported onto the recorded sub-level anchor.
            id("sable", "freeze_player"),
            id("sablecleanup", "open_sable_list"),
            id("sablecleanup", "diagram_too_large"),
            id("sablecleanup", "diagram_data"),
            id("sablecleanup", "disassemble_tilt_warning"),
            id("sablecleanup", "schematic_bearing_warning"),
            id("sablecleanup", "schematic_list_data"),
            id("sablecleanup", "schematic_preview_data"));

    private ReplayPayloadPolicy() {
    }

    /**
     * These are login/session transactions, not recorded world state. The mod running on the
     * ReplayServer sends a fresh authoritative transaction when the replay viewer joins. Replaying
     * the original client's cached transaction can interleave two batches in a client-global
     * accumulator and corrupt both.
     */
    public static boolean isConnectionScoped(ResourceLocation id) {
        return CONNECTION_SCOPED.contains(id);
    }

    /** True when the payload must never be persisted or delivered during replay playback. */
    public static boolean isTransientClientEffect(ResourceLocation id) {
        return TRANSIENT_CLIENT_EFFECTS.contains(id);
    }

    /**
     * Allows a mod to declare that one of its clientbound payloads has no replay-visible effect.
     * Registrations are process-wide and are combined with the user's config on each recording.
     * Payloads that carry world state must not be registered here.
     */
    public static void registerRecordingExclusion(ResourceLocation id) {
        MOD_RECORDING_EXCLUSIONS.add(id);
    }

    /** Removes an exclusion previously registered through {@link #registerRecordingExclusion}. */
    public static void unregisterRecordingExclusion(ResourceLocation id) {
        MOD_RECORDING_EXCLUSIONS.remove(id);
    }

    /** True when this payload should be delivered live but omitted from newly made recordings. */
    public static boolean isExcludedFromRecording(ResourceLocation id) {
        return MOD_RECORDING_EXCLUSIONS.contains(id)
                || configuredRecordingExclusions.contains(id);
    }

    /** Reloads user exclusions immediately before a recording begins. */
    public static synchronized void reloadRecordingExclusions() {
        if (Files.notExists(CONFIG_PATH)) {
            try {
                Files.createDirectories(CONFIG_PATH.getParent());
                Files.writeString(CONFIG_PATH, GSON.toJson(new RecordingConfig()), StandardCharsets.UTF_8);
            } catch (IOException exception) {
                LOGGER.error("Unable to create recording payload config {}", CONFIG_PATH, exception);
                configuredRecordingExclusions = Set.of();
                return;
            }
        }

        try {
            RecordingConfig config = GSON.fromJson(
                    Files.readString(CONFIG_PATH, StandardCharsets.UTF_8), RecordingConfig.class);
            if (config == null || config.ignoredCustomPayloads == null) {
                configuredRecordingExclusions = Set.of();
                return;
            }

            Set<ResourceLocation> parsed = ConcurrentHashMap.newKeySet();
            for (String value : config.ignoredCustomPayloads) {
                ResourceLocation id = value == null ? null : ResourceLocation.tryParse(value);
                if (id == null) {
                    LOGGER.warn("Ignoring invalid custom payload id in {}: {}", CONFIG_PATH, value);
                } else {
                    parsed.add(id);
                }
            }
            configuredRecordingExclusions = Set.copyOf(parsed);
            if (!parsed.isEmpty()) {
                LOGGER.info("Loaded {} custom payload recording exclusion(s)", parsed.size());
            }
        } catch (RuntimeException | IOException exception) {
            LOGGER.error("Unable to read recording payload config {}; keeping no user exclusions",
                    CONFIG_PATH, exception);
            configuredRecordingExclusions = Set.of();
        }
    }

    private static ResourceLocation id(String namespace, String path) {
        return ResourceLocation.fromNamespaceAndPath(namespace, path);
    }

    private static final class RecordingConfig {
        @SuppressWarnings("unused")
        private List<String> ignoredCustomPayloads = new ArrayList<>();
    }
}
