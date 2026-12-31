package dev.flashbackfix.mixin;

import dev.flashbackfix.compat.PaletteIdDiagnostics;
import net.minecraft.core.IdMap;
import net.minecraft.world.level.chunk.HashMapPalette;
import net.minecraft.world.level.chunk.LinearPalette;
import net.minecraft.world.level.chunk.SingleValuePalette;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin({SingleValuePalette.class, LinearPalette.class, HashMapPalette.class})
public abstract class MixinPaletteWriteDiagnostics {
    @Redirect(method = "write", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/IdMap;getId(Ljava/lang/Object;)I"))
    private int flashbackNeoForgeFixed$checkPaletteId(IdMap<?> registry, Object value) {
        return PaletteIdDiagnostics.getId(registry, value);
    }
}
