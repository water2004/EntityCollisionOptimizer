package org.edtp.entitycollisionoptimizer.gametest.mixin;

import net.minecraft.world.level.chunk.LevelChunkSection;
import org.edtp.entitycollisionoptimizer.collision.blocks.CollisionRows;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "org.edtp.entitycollisionoptimizer.collision.blocks.BlockMaskScan", remap = false)
public interface BlockMaskScanAccess {
    @Accessor("rows") CollisionRows[] eco$rows();
    @Accessor("sectionCount") int eco$sectionCount();
    @Accessor("sections") LevelChunkSection[] eco$sections();
    @Accessor("section") LevelChunkSection eco$currentSection();
}
