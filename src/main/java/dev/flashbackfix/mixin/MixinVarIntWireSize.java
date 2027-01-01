package dev.flashbackfix.mixin;

import net.minecraft.network.VarInt;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Packet Fixer changes the maximum readable VarInt length. Its constant hook also
 * changes the return value of getByteSize for negative values when unlimited sizes
 * are enabled. Size calculations must always describe the bytes written by VarInt.write.
 */
@Mixin(value = VarInt.class, priority = 2000)
public abstract class MixinVarIntWireSize {
    @Inject(method = "getByteSize", at = @At("HEAD"), cancellable = true)
    private static void flashbackNeoForgeFixed$actualWireSize(
            int value, CallbackInfoReturnable<Integer> cir) {
        int bytes = 1;
        while ((value & ~0x7F) != 0) {
            value >>>= 7;
            bytes++;
        }
        cir.setReturnValue(bytes);
    }
}
