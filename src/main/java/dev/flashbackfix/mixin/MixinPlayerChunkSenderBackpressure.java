package dev.flashbackfix.mixin;

import dev.flashbackfix.compat.ReplayChunkSectionSize;
import net.minecraft.network.Connection;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.PlayerChunkSender;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Bounds the chunk-send path that otherwise exhausts the heap during Flashback replays.
 *
 * <p>Two failure modes are addressed:</p>
 *
 * <ol>
 *   <li><b>Unbounded outbound queue.</b> Flashback's {@code MixinPlayerChunkSender} resets
 *   {@code unacknowledgedBatches}/{@code batchQuota} at the head of {@code sendNextChunks}, which
 *   defeats vanilla's batch flow control and lets chunk packets pile up in the Netty outbound
 *   buffer (observed at ~2.1 GB on a single IO thread). We stop sending a batch while the
 *   connection's channel is above its write-buffer high-water mark, so the queue drains before more
 *   chunks are queued.</li>
 *   <li><b>Oversized chunk buffers.</b> Suspicious section size estimates are checked against
 *   bounded wire encoding before sending. Only chunks that fail this check are omitted.</li>
 * </ol>
 *
 * <p>Vanilla removes collected chunks from the pending set. Oversized chunks are omitted from
 * the returned batch and are not retried automatically. They require a fresh tracking request
 * after the underlying chunk data has been corrected.</p>
 */
@Mixin(PlayerChunkSender.class)
public abstract class MixinPlayerChunkSenderBackpressure {
    @Unique private static final Logger FLASHBACK_NEOFORGE_FIXED$LOGGER =
            LoggerFactory.getLogger("FlashbackNeoForgeFixed");

    @Inject(method = "sendNextChunks", at = @At("HEAD"), cancellable = true)
    private void flashbackNeoForgeFixed$stopWhenChannelBackedUp(ServerPlayer player, CallbackInfo ci) {
        Connection connection = player.connection.getConnection();
        if (connection != null && connection.channel() != null && !connection.channel().isWritable()) {
            ci.cancel();
        }
    }

    @Inject(method = "collectChunksToSend", at = @At("RETURN"), cancellable = true)
    private void flashbackNeoForgeFixed$filterOversizedChunks(
            ChunkMap chunkMap, ChunkPos center, CallbackInfoReturnable<List<LevelChunk>> cir) {
        List<LevelChunk> chunks = cir.getReturnValue();
        List<LevelChunk> filtered = null;
        for (int i = 0; i < chunks.size(); i++) {
            LevelChunk chunk = chunks.get(i);
            // Some modded palettes report enormous sizes while writing a normal-sized section.
            // Check the bounded wire encoding before deciding to omit the chunk.
            if (ReplayChunkSectionSize.checkedSize(chunk) < 0) {
                if (filtered == null) {
                    filtered = new ArrayList<>(chunks.subList(0, i));
                }
                FLASHBACK_NEOFORGE_FIXED$LOGGER.warn(
                        "Omitting chunk {} whose section encoding failed the size check",
                        chunk.getPos());
            } else if (filtered != null) {
                filtered.add(chunk);
            }
        }
        if (filtered != null) {
            cir.setReturnValue(filtered);
        }
    }
}
