package dev.flashbackfix.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.moulberry.flashback.playback.ReplayServer;
import dev.flashbackfix.compat.ReplayChunkSendBudget;
import io.netty.channel.Channel;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.List;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.PlayerChunkSender;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerChunkSender.class)
public abstract class MixinReplayChunkSender {
    @Shadow @Final private LongSet pendingChunks;
    @Unique private ReplayChunkSendBudget flashbackNeoForgeFixed$budget;

    // Flashback resets vanilla's unacknowledgedBatches every send. Keep our own window.
    @Inject(method = "sendNextChunks", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/network/PlayerChunkSender;collectChunksToSend("
                    + "Lnet/minecraft/server/level/ChunkMap;Lnet/minecraft/world/level/ChunkPos;)Ljava/util/List;"),
            cancellable = true)
    private void flashbackNeoForgeFixed$waitForClient(ServerPlayer player, CallbackInfo ci) {
        if (!(player.getServer() instanceof ReplayServer)) {
            return;
        }
        if (flashbackNeoForgeFixed$budget == null) {
            flashbackNeoForgeFixed$budget = new ReplayChunkSendBudget();
        }
        Channel channel = player.connection.getConnection().channel();
        if (!flashbackNeoForgeFixed$budget.canSend() || (channel != null && !channel.isWritable())) {
            ci.cancel();
        }
    }

    @ModifyExpressionValue(method = "sendNextChunks", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/network/PlayerChunkSender;collectChunksToSend("
                    + "Lnet/minecraft/server/level/ChunkMap;Lnet/minecraft/world/level/ChunkPos;)Ljava/util/List;"))
    private List<LevelChunk> flashbackNeoForgeFixed$limitBatch(List<LevelChunk> chunks) {
        return flashbackNeoForgeFixed$budget == null ? chunks
                : flashbackNeoForgeFixed$budget.select(chunks, pendingChunks);
    }

    @Inject(method = "onChunkBatchReceivedByClient", at = @At("HEAD"))
    private void flashbackNeoForgeFixed$acknowledge(float desired, CallbackInfo ci) {
        if (flashbackNeoForgeFixed$budget != null) {
            flashbackNeoForgeFixed$budget.acknowledge();
        }
    }
}
