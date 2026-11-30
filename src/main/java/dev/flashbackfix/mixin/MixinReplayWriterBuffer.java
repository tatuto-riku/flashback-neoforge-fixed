package dev.flashbackfix.mixin;

import com.moulberry.flashback.io.ReplayWriter;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Prevents large replay chunks from repeatedly copying all previously written bytes while growing. */
@Mixin(value = ReplayWriter.class, remap = false)
public abstract class MixinReplayWriterBuffer {

    @Redirect(method = "<init>", at = @At(value = "INVOKE",
            target = "Lio/netty/buffer/Unpooled;buffer()Lio/netty/buffer/ByteBuf;"), require = 1)
    private ByteBuf flashbackNeoForgeFixed$useSegmentedReplayBuffer() {
        // Netty's ordinary buffer becomes linear above 4 MiB and grows in 4 MiB increments, copying
        // the complete replay chunk each time. CompositeByteBuf adds segments instead. 1024 permits
        // a full high-volume five-minute chunk without triggering component consolidation.
        return Unpooled.compositeBuffer(1024);
    }
}
