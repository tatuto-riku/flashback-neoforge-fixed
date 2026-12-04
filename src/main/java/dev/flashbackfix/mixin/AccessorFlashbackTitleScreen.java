package dev.flashbackfix.mixin;

import java.util.List;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.TitleScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Accesses members added to TitleScreen by Flashback's higher-priority title-screen mixin. */
@Mixin(value = TitleScreen.class, priority = 500)
public interface AccessorFlashbackTitleScreen {

    @Accessor(value = "normalMenuWidgets", remap = false)
    List<AbstractWidget> flashbackNeoForgeFixed$getNormalMenuWidgets();

    @Invoker(value = "createOrPositionOpenSelectReplayScreenButton", remap = false)
    void flashbackNeoForgeFixed$createOrPositionOpenSelectReplayScreenButton(boolean allowCreating);
}
