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

	// shortcut: a whole chunk in one tick; spread it over ticks again if big erases stall the server
	static void tick() {
		Job job = JOBS.poll();
		if (job == null) {
			return;
		}
		ServerLevel level = job.level();
		Predicate<BlockState> wanted = wanted(job.blocks());
		LevelChunkSection[] sections = level.getChunk(job.chunk().x, job.chunk().z).getSections();
		Deque<BlockPos> holes = new ArrayDeque<>();
		for (int i = 0; i < sections.length; i++) {
			// the palette tells without a scan that most sections hold nothing to erase
			if (!sections[i].maybeHas(wanted)) {
				continue;
			}
			int minY = SectionPos.sectionToBlockCoord(level.getSectionYFromSectionIndex(i));
			for (int n = 0; n < 4096; n++) {
				BlockPos pos = job.chunk().getBlockAt(n & 15, minY + (n >> 8), n >> 4 & 15);
				BlockState state = level.getBlockState(pos);
				if (!wanted.test(state)) {
					continue;
				}
				level.setBlock(pos, job.blocks().contains(state.getBlock()) ? Blocks.AIR.defaultBlockState()
						: state.setValue(BlockStateProperties.WATERLOGGED, false), FLAGS);
				holes.add(pos);
			}
		}
		settle(level, holes);
	}

	/**
	 * Tells the neighbours about the holes: unsupported blocks vanish, liquids flow, sand falls. Done by hand
	 * because the game's own shape updates drop items.
	 */
	private static void settle(ServerLevel level, Deque<BlockPos> holes) {
		while (!holes.isEmpty()) {
			BlockPos hole = holes.poll();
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

	static void clear() {
		JOBS.clear();
	}
}
