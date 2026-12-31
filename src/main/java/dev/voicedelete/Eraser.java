package dev.voicedelete;

import java.util.ArrayDeque;
import java.util.Queue;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.entity.EntityTypeTest;

/** Removes named blocks and entities from the speaker's chunk. Server thread only. */
final class Eraser {
	private static final int BLOCKS_PER_TICK = 4096;
	private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS
			| Block.UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS;

	private record Job(ServerLevel level, ChunkPos chunk, Set<Block> blocks) {}

	private static final Queue<Job> JOBS = new ArrayDeque<>();
	/** Position inside the chunk reached by the first job. */
	private static int next;

	static void erase(ServerPlayer player, Set<String> ids) {
		ServerLevel level = player.level();
		ChunkPos chunk = player.chunkPosition();
		level.getEntities(EntityTypeTest.forClass(Entity.class), e -> !(e instanceof Player)
				&& e.chunkPosition().equals(chunk)
				&& ids.contains(EntityType.getKey(e.getType()).toString())).forEach(Entity::discard);

		Set<Block> blocks = BuiltInRegistries.BLOCK.stream()
				.filter(b -> ids.contains(BuiltInRegistries.BLOCK.getKey(b).toString()))
				.collect(Collectors.toSet());
		Job job = new Job(level, chunk, blocks);
		if (!blocks.isEmpty() && !JOBS.contains(job)) {
			JOBS.add(job);
		}
	}

	static void tick() {
		for (int budget = BLOCKS_PER_TICK; budget > 0 && !JOBS.isEmpty(); budget--) {
			Job job = JOBS.peek();
			ServerLevel level = job.level();
			BlockPos pos = job.chunk().getBlockAt(next & 15, level.getMinY() + (next >> 8), next >> 4 & 15);
			next++;
			if (pos.getY() > level.getMaxY()) {
				JOBS.remove();
				next = 0;
				continue;
			}
			BlockState state = level.getBlockState(pos);
			if (job.blocks().contains(state.getBlock())) {
				level.setBlock(pos, Blocks.AIR.defaultBlockState(), FLAGS);
			} else if (job.blocks().contains(Blocks.WATER) && state.hasProperty(BlockStateProperties.WATERLOGGED)
					&& state.getValue(BlockStateProperties.WATERLOGGED)) {
				level.setBlock(pos, state.setValue(BlockStateProperties.WATERLOGGED, false), FLAGS);
			}
		}
	}

	static void clear() {
		JOBS.clear();
		next = 0;
	}
}
