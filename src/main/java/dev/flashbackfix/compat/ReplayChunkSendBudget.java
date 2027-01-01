package dev.flashbackfix.compat;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Per-viewer limits for Flashback's integrated server. Accessed on the server thread. */
public final class ReplayChunkSendBudget {
    private static final Logger LOGGER = LoggerFactory.getLogger("FlashbackNeoForgeFixed");
    private static final int MAX_SECTION_BYTES = 8 * 1024 * 1024;
    private static final int MAX_BATCH_BYTES = 16 * 1024 * 1024;
    private int outstanding;

    public boolean canSend() {
        return outstanding < 4;
    }

    public void acknowledge() {
        if (outstanding > 0) {
            outstanding--;
        }
    }

    public List<LevelChunk> select(List<LevelChunk> candidates, LongSet pending) {
        if (candidates.isEmpty()) {
            return candidates;
        }
        List<LevelChunk> batch = new ArrayList<>(Math.min(256, candidates.size()));
        int remaining = MAX_BATCH_BYTES;
        for (int i = 0; i < candidates.size(); i++) {
            LevelChunk chunk = candidates.get(i);
            int size;
            try {
                size = batch.size() == 256 ? Integer.MAX_VALUE : checkedSize(chunk);
            } catch (IndexOutOfBoundsException invalid) {
                LOGGER.warn("Skipping replay chunk {} that failed bounded section encoding", chunk.getPos(), invalid);
                continue;
            }
            if (size > remaining) {
                // Vanilla already removed every candidate. Restore the unsent suffix so that
                // movement, unloads and seeks can still invalidate it through the normal queue.
                for (int j = i; j < candidates.size(); j++) {
                    pending.add(candidates.get(j).getPos().toLong());
                }
                break;
            }
            batch.add(chunk);
            remaining -= size;
        }
        if (!batch.isEmpty()) {
            outstanding++;
        }
        return batch;
    }

    public static int checkedSize(LevelChunk chunk) {
        long estimate = 0;
        for (LevelChunkSection section : chunk.getSections()) {
            int size = section.getSerializedSize();
            estimate += size;
            if (size < 0 || estimate > MAX_SECTION_BYTES) {
                return measure(chunk);
            }
        }
        return (int) estimate;
    }

    // Some modded palettes report an enormous estimate but write a normal amount of data.
    private static int measure(LevelChunk chunk) {
        ByteBuf scratch = Unpooled.buffer(4096, MAX_SECTION_BYTES);
        try {
            ClientboundLevelChunkPacketData.extractChunkData(new FriendlyByteBuf(scratch), chunk);
            return scratch.writerIndex();
        } finally {
            scratch.release();
        }
    }
}
