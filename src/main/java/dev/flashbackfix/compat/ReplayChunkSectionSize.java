package dev.flashbackfix.compat;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Checks suspicious section size estimates against the actual, bounded wire encoding. */
public final class ReplayChunkSectionSize {
    public static final int MAX_BYTES = 8 * 1024 * 1024;
    private static final Logger LOGGER = LoggerFactory.getLogger("FlashbackNeoForgeFixed");
    private static final AtomicInteger DIAGNOSTICS = new AtomicInteger();

    private ReplayChunkSectionSize() {}

    public static long estimate(LevelChunk chunk) {
        long size = 0;
        for (LevelChunkSection section : chunk.getSections()) {
            size += section.getSerializedSize();
        }
        return size;
    }

    /**
     * Normal chunks use vanilla's fast size estimate. For suspicious estimates, serialize into
     * a buffer with a hard capacity limit so a broken estimate cannot allocate gigabytes.
     * Returns -1 if the actual encoding exceeds the limit or cannot be written.
     */
    public static int checkedSize(LevelChunk chunk) {
        long estimate = estimate(chunk);
        if (estimate >= 0 && estimate <= MAX_BYTES) {
            return (int) estimate;
        }
        ByteBuf storage = Unpooled.buffer(4096, MAX_BYTES);
        try {
            FriendlyByteBuf output = new FriendlyByteBuf(storage);
            for (LevelChunkSection section : chunk.getSections()) {
                section.write(output);
            }
            int actual = storage.writerIndex();
            if (DIAGNOSTICS.getAndIncrement() < 20) {
                LOGGER.warn("Chunk {} reports {} section bytes but actually writes {}; using wire size",
                        chunk.getPos(), estimate, actual);
                for (int i = 0; i < chunk.getSections().length; i++) {
                    LevelChunkSection section = chunk.getSections()[i];
                    int states = section.getStates().getSerializedSize();
                    int biomes = section.getBiomes().getSerializedSize();
                    if (states < 0 || biomes < 0 || states > MAX_BYTES || biomes > MAX_BYTES) {
                        LOGGER.warn("Chunk {} section {}: states {} ({}), biomes {} ({})",
                                chunk.getPos(), i, states, section.getStates().getClass().getName(),
                                biomes, section.getBiomes().getClass().getName());
                        break;
                    }
                }
            }
            return actual;
        } catch (RuntimeException exception) {
            if (DIAGNOSTICS.getAndIncrement() < 20) {
                LOGGER.warn("Cannot encode chunk {} within {} bytes (estimate {}): {}",
                        chunk.getPos(), MAX_BYTES, estimate, exception.toString());
            }
            return -1;
        } finally {
            storage.release();
        }
    }
}
