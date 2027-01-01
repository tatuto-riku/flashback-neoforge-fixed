package dev.flashbackfix.mixin;

import dev.flashbackfix.compat.ReplayChunkSectionSize;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Use the bounded wire-size check when vanilla's section size estimate is implausible. */
@Mixin(ClientboundLevelChunkPacketData.class)
public abstract class MixinChunkPacketSectionSize {
    @Redirect(method = "<init>(Lnet/minecraft/world/level/chunk/LevelChunk;)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/network/protocol/game/ClientboundLevelChunkPacketData;calculateChunkSize(Lnet/minecraft/world/level/chunk/LevelChunk;)I"))
    private static int flashbackNeoForgeFixed$checkedSectionSize(LevelChunk chunk) {
        int size = ReplayChunkSectionSize.checkedSize(chunk);
        if (size < 0) {
            throw new IllegalStateException("Chunk " + chunk.getPos() + " exceeds the section encoding limit");
        }
        return size;
    }
}
