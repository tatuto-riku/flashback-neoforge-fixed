package dev.flashbackfix.mixin;

import com.moulberry.flashback.playback.ReplayServer;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Farwheel 1.1.0 creates Flywheel visuals while DH bakes block models. On replay
 * loader threads Flywheel may have no visual embedding, which throws during
 * the DH event. Leave the event untouched so DH can bake the regular model.
 */
@Pseudo
@Mixin(targets = "com.larvey.farwheel.ModelOverride", remap = false)
public abstract class MixinFarwheelReplayModelOverride {
    @Inject(method = "onBlockModelOverridden(Lcom/seibel/distanthorizons/api/methods/events/sharedParameterObjects/DhApiEventParam;)V",
            at = @At("HEAD"), cancellable = true, remap = false)
    private void flashbackNeoForgeFixed$avoidReplayVisualCreation(@Coerce Object event, CallbackInfo ci) {
        if (Minecraft.getInstance().getSingleplayerServer() instanceof ReplayServer) {
            ci.cancel();
        }
    }
}
