package dev.flashbackfix.mixin;

import com.moulberry.flashback.screen.SaveReplayScreen;
import dev.flashbackfix.compat.ReplayExportCompat;
import java.nio.file.Path;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Covers the manual save screen used when Flashback does not auto-save a finished recording. */
@Mixin(value = SaveReplayScreen.class, remap = false)
public abstract class MixinSaveReplayScreenAsyncExport {

    @Redirect(method = "saveReplay()V", at = @At(value = "INVOKE",
            target = "Lcom/moulberry/flashback/record/ReplayExporter;export(Ljava/nio/file/Path;Ljava/nio/file/Path;Ljava/lang/String;)V"),
            require = 1)
    private void flashbackNeoForgeFixed$exportReplayOffRenderThread(
            Path recordFolder, Path outputFile, String replayName) {
        ReplayExportCompat.exportAsync(recordFolder, outputFile, replayName);
    }
}
