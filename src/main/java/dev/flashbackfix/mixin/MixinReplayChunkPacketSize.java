package dev.flashbackfix.mixin;

import com.moulberry.flashback.playback.ReplayServer;
import dev.flashbackfix.compat.ReplayChunkSendBudget;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClientboundLevelChunkPacketData.class)
public abstract class MixinReplayChunkPacketSize {
    @Inject(method = "calculateChunkSize", at = @At("HEAD"), cancellable = true)
    private static void flashbackNeoForgeFixed$boundAllocation(LevelChunk chunk,
            CallbackInfoReturnable<Integer> cir) {
        if (chunk.getLevel().getServer() instanceof ReplayServer) {
            cir.setReturnValue(ReplayChunkSendBudget.checkedSize(chunk));
        }
    }
}
