package dev.voicedelete;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class EraserTest {
	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	/** A section is skipped unless this accepts one of its states, so waterlogged blocks must pass. */
	@Test
	void wantedPicksNamedBlocksAndWaterlogged() {
		BlockState wet = Blocks.OAK_STAIRS.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true);
		assertTrue(Eraser.wanted(Set.of(Blocks.STONE)).test(Blocks.STONE.defaultBlockState()));
		assertFalse(Eraser.wanted(Set.of(Blocks.STONE)).test(wet));
		assertTrue(Eraser.wanted(Set.of(Blocks.WATER)).test(wet));
		assertFalse(Eraser.wanted(Set.of(Blocks.WATER)).test(Blocks.OAK_STAIRS.defaultBlockState()));
	}
}
