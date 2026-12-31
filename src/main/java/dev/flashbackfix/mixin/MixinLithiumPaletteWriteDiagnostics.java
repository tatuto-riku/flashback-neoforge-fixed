package dev.flashbackfix.mixin;

import dev.flashbackfix.compat.PaletteIdDiagnostics;
import net.minecraft.core.IdMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = "net.caffeinemc.mods.lithium.common.world.chunk.LithiumHashPalette", remap = false)
public abstract class MixinLithiumPaletteWriteDiagnostics {
    @Redirect(method = "write", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/IdMap;getId(Ljava/lang/Object;)I", remap = false),
            remap = false)
    private int flashbackNeoForgeFixed$checkPaletteId(IdMap<?> registry, Object value) {
        return PaletteIdDiagnostics.getId(registry, value);
    }
}
