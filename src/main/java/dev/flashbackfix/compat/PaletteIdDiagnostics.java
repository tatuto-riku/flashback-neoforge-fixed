package dev.flashbackfix.compat;

import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.IdMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Reports block states that cannot be represented by the active network registry. */
public final class PaletteIdDiagnostics {
    private static final Logger LOGGER = LoggerFactory.getLogger("FlashbackNeoForgeFixed");
    private static final AtomicInteger WARNINGS = new AtomicInteger();

    private PaletteIdDiagnostics() {}

    @SuppressWarnings({"rawtypes", "unchecked"})
    public static int getId(IdMap<?> registry, Object value) {
        int id = ((IdMap) registry).getId(value);
        if (id < 0 && value instanceof BlockState state && WARNINGS.getAndIncrement() < 20) {
            LOGGER.warn("Unmapped block state in chunk palette: {} (block key {}, block ID {}, state class {})",
                    state, BuiltInRegistries.BLOCK.getKey(state.getBlock()),
                    BuiltInRegistries.BLOCK.getId(state.getBlock()), state.getClass().getName());
        }
        return id;
    }
}
