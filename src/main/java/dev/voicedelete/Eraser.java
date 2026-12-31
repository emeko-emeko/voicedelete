package dev.voicedelete;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Queue;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.entity.EntityTypeTest;

/** Removes named blocks and entities from the speaker's chunk. Server thread only. */
final class Eraser {
	private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS
			| Block.UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS;

	private record Job(ServerLevel level, ChunkPos chunk, Set<Block> blocks) {}

	private static final Queue<Job> JOBS = new ArrayDeque<>();
	private static final long BUDGET_NANOS = 5_000_000;
	private static Run current;

	static void erase(ServerLevel level, ChunkPos chunk, Set<String> ids) {
		level.getEntities(EntityTypeTest.forClass(Entity.class), e -> !(e instanceof Player) && VoiceDeleteMod.erasable(e.getType())
				&& e.chunkPosition().equals(chunk)
				&& ids.contains(EntityType.getKey(e.getType()).toString())).forEach(e -> {
			// chest and hopper minecarts and chest boats would drop their contents on discard
			if (e instanceof Container container) {
				container.clearContent();
			}
			e.discard();
		});

		Set<Block> blocks = BuiltInRegistries.BLOCK.stream()
				.filter(b -> ids.contains(BuiltInRegistries.BLOCK.getKey(b).toString()))
				.collect(Collectors.toCollection(HashSet::new));
		if (blocks.contains(Blocks.WATER)) {
			blocks.add(Blocks.BUBBLE_COLUMN);
		}
		Job job = new Job(level, chunk, blocks);
		if (!blocks.isEmpty() && !JOBS.contains(job)) {
			JOBS.add(job);
		}
	}

	/** States to change: the named blocks, and with water also everything waterlogged. */
	static Predicate<BlockState> wanted(Set<Block> blocks) {
		boolean water = blocks.contains(Blocks.WATER);
		return state -> blocks.contains(state.getBlock()) || water && state.hasProperty(BlockStateProperties.WATERLOGGED)
				&& state.getValue(BlockStateProperties.WATERLOGGED);
	}

	/** A job under way: the chunk is scanned first, then the neighbours of the holes are told. */
	private static final class Run {
		private final Job job;
		private final Predicate<BlockState> wanted;
		private final Deque<BlockPos> holes = new ArrayDeque<>();
		private int section;
		private int block;

		Run(Job job) {
			this.job = job;
			this.wanted = wanted(job.blocks());
		}

		/** One block position or one hole; false when there is nothing left. */
		boolean step() {
			ServerLevel level = job.level();
			LevelChunkSection[] sections = level.getChunk(job.chunk().x, job.chunk().z).getSections();
			if (section < sections.length) {
				// the palette tells without a scan that most sections hold nothing to erase
				if (block == 0 && !sections[section].maybeHas(wanted)) {
					section++;
					return true;
				}
				int minY = SectionPos.sectionToBlockCoord(level.getSectionYFromSectionIndex(section));
				erase(job.chunk().getBlockAt(block & 15, minY + (block >> 8), block >> 4 & 15));
				if (++block == 4096) {
					block = 0;
					section++;
				}
				return true;
			}
			BlockPos hole = holes.poll();
			if (hole == null) {
				return false;
			}
			settle(hole);
			return true;
		}

		private void erase(BlockPos pos) {
			BlockState state = job.level().getBlockState(pos);
			if (wanted.test(state)) {
				job.level().setBlock(pos, job.blocks().contains(state.getBlock()) ? Blocks.AIR.defaultBlockState()
						: state.setValue(BlockStateProperties.WATERLOGGED, false), FLAGS);
				holes.add(pos);
			}
		}

		/**
		 * Tells the neighbours about a hole: unsupported blocks vanish, liquids flow, sand falls. Done by hand
		 * because the game's own shape updates drop items.
		 */
		private void settle(BlockPos hole) {
			ServerLevel level = job.level();
			for (Direction side : Direction.values()) {
				BlockPos pos = hole.relative(side);
				BlockState state = level.getBlockState(pos);
				if (state.isAir()) {
					continue;
				}
				BlockState updated = Block.updateFromNeighbourShapes(state, level, pos);
				if (updated.isAir()) {
					// a plant in water leaves the water behind; what stood on it is checked next
					level.setBlock(pos, state.getFluidState().createLegacyBlock(), FLAGS);
					holes.add(pos);
				} else if (updated != state) {
					level.setBlock(pos, updated, FLAGS);
				}
			}
			level.updateNeighborsAt(hole, level.getBlockState(hole).getBlock());
		}
	}

	/** Works for a few milliseconds, so a big erase takes several ticks instead of stalling one. */
	static void tick() {
		long deadline = System.nanoTime() + BUDGET_NANOS;
		do {
			if (current == null) {
				Job job = JOBS.poll();
				if (job == null) {
					return;
				}
				current = new Run(job);
			}
			if (!current.step()) {
				current = null;
			}
		} while (System.nanoTime() < deadline);
	}

	static void clear() {
		JOBS.clear();
		current = null;
	}
}
