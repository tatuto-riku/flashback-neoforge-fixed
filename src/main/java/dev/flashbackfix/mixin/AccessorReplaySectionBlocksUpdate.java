package dev.flashbackfix.mixin;

import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ClientboundSectionBlocksUpdatePacket.class)
public interface AccessorReplaySectionBlocksUpdate {
    @Accessor("states")
    BlockState[] flashbackNeoForgeFixed$getStates();
}
