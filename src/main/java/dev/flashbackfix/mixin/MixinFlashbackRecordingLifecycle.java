package dev.flashbackfix.mixin;

import com.moulberry.flashback.Flashback;
import dev.flashbackfix.compat.ReplayExportCompat;
import dev.flashbackfix.compat.ReplayPayloadPolicy;
import java.nio.file.Path;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = Flashback.class, remap = false)
public abstract class MixinFlashbackRecordingLifecycle {

    @Inject(method = "startRecordingReplay()V", at = @At("HEAD"), require = 0)
    private static void flashbackNeoForgeFixed$reloadPayloadExclusions(CallbackInfo ci) {
        ReplayPayloadPolicy.reloadRecordingExclusions();
    }

    @Redirect(method = "finishRecordingReplay()V", at = @At(value = "INVOKE",
            target = "Lcom/moulberry/flashback/record/ReplayExporter;export(Ljava/nio/file/Path;Ljava/nio/file/Path;Ljava/lang/String;)V"),
            require = 1)
    private static void flashbackNeoForgeFixed$exportReplayOffRenderThread(
            Path recordFolder, Path outputFile, String replayName) {
        ReplayExportCompat.exportAsync(recordFolder, outputFile, replayName);
    }
}
