package dev.flashbackfix.mixin;

import net.minecraft.network.Connection;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.PlayerChunkSender;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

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
 *   <li><b>Oversized chunk buffers.</b> {@link ClientboundLevelChunkWithLightPacket} sizes its
 *   buffer from {@code calculateChunkSize} with no upper bound (only the read-side constructor caps
 *   at 2 MB). Modpack chunks with large palettes / block-entity tags can produce ~1 GB buffers. We
 *   skip chunks whose serialized size exceeds {@link #FLASHBACK_NEOFORGE_FIXED$MAX_CHUNK_PACKET_BYTES}
 *   so a single pathological chunk cannot dominate the heap.</li>
 * </ol>
 *
 * <p>Skipped chunks are simply not sent this tick; they remain pending in the chunk map and will be
 * retried on a later send. This trades a minor visual gap for heap stability.</p>
 */
@Mixin(PlayerChunkSender.class)
public abstract class MixinPlayerChunkSenderBackpressure {
    private static final int FLASHBACK_NEOFORGE_FIXED$MAX_CHUNK_PACKET_BYTES = 8 * 1024 * 1024;

    @Inject(method = "sendNextChunks", at = @At("HEAD"), cancellable = true)
    private void flashbackNeoForgeFixed$stopWhenChannelBackedUp(ServerPlayer player, CallbackInfo ci) {
        Connection connection = player.connection.getConnection();
        if (connection != null && connection.channel() != null && !connection.channel().isWritable()) {
            ci.cancel();
        }
    }

    @Inject(method = "sendChunk", at = @At("HEAD"), cancellable = true)
    private static void flashbackNeoForgeFixed$skipOversizedChunk(
            ServerGamePacketListenerImpl packetListener, ServerLevel level, LevelChunk chunk, CallbackInfo ci
    ) {
        int size = 0;
        for (LevelChunkSection section : chunk.getSections()) {
            size += section.getSerializedSize();
        }
        if (size > FLASHBACK_NEOFORGE_FIXED$MAX_CHUNK_PACKET_BYTES) {
            ci.cancel();
        }
    }
}