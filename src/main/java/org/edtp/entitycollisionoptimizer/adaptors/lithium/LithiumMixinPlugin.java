package org.edtp.entitycollisionoptimizer.adaptors.lithium;

import net.fabricmc.loader.api.FabricLoader;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;

/** Optional bridge only: no Lithium classes are linked when the mod is absent. */
public final class LithiumMixinPlugin implements IMixinConfigPlugin {
    @Override
    public boolean shouldApplyMixin(String target, String mixin) {
        return FabricLoader.getInstance().isModLoaded("lithium");
    }
}
