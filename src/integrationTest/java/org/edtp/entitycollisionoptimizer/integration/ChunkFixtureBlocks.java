package org.edtp.entitycollisionoptimizer.integration;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.LinkedHashMap;
import java.util.SequencedMap;

/** Restore the ticket rings and both dimension transfer rooms after the trial. */
final class ChunkFixtureBlocks implements AutoCloseable {
    private record Location(ServerLevel level, BlockPos pos) {}
    private final SequencedMap<Location, BlockState> saved = new LinkedHashMap<>();

    void set(ServerLevel level, BlockPos pos, BlockState state, int flags) {
        saved.putIfAbsent(new Location(level, pos.immutable()), level.getBlockState(pos));
        level.setBlock(pos, state, flags);
    }

    void room(ServerLevel level, ChunkPos chunk) {
        BlockPos origin = chunk.getWorldPosition();
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) for (int y = 69; y <= 80; y++) {
            boolean wall = x == 0 || x == 15 || z == 0 || z == 15 || y == 69 || y == 80;
            set(level, origin.offset(x, y, z), (wall ? Blocks.STONE : Blocks.AIR).defaultBlockState(), 2);
        }
    }

    @Override public void close() {
        saved.reversed().forEach((location, state) -> location.level.setBlock(location.pos, state, 2));
        saved.clear();
    }
}
