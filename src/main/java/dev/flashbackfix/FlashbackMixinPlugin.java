package dev.flashbackfix;

import java.util.List;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Check the remapped classes without loading a mixin target during transformation. */
public final class FlashbackMixinPlugin implements IMixinConfigPlugin {
    private boolean available;

    static boolean hasReplayClasses() {
        ClassLoader loader = FlashbackMixinPlugin.class.getClassLoader();
        return loader.getResource("com/moulberry/flashback/playback/ReplayServer.class") != null
                && loader.getResource("com/moulberry/flashback/action/ActionRegistry.class") != null;
    }

    @Override
    public void onLoad(String mixinPackage) {
        available = hasReplayClasses();
        if (!available) {
            System.getLogger("FlashbackNeoForgeFixed").log(System.Logger.Level.WARNING,
                    "Flashback replay classes unavailable. Skipping compatibility mixins. "
                            + "Check Flashback and Sinytra Connector versions.");
        }
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return available;
    }

    @Override public String getRefMapperConfig() { return null; }
    @Override public List<String> getMixins() { return null; }
    @Override public void acceptTargets(Set<String> mine, Set<String> others) {}
    @Override public void preApply(String name, ClassNode node, String mixin, IMixinInfo info) {}
    @Override public void postApply(String name, ClassNode node, String mixin, IMixinInfo info) {}
}
