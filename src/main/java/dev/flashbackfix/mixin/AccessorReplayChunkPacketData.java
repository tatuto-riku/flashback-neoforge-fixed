package dev.flashbackfix.mixin;

import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ClientboundLevelChunkPacketData.class)
public interface AccessorReplayChunkPacketData {
    @Mutable
    @Accessor("buffer")
    void flashbackNeoForgeFixed$setBuffer(byte[] buffer);
}
