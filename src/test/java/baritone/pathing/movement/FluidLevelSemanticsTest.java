/*
 * This file is part of Baritone.
 *
 * Baritone is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Lesser General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Baritone is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with Baritone.  If not, see <https://www.gnu.org/licenses/>.
 */

package baritone.pathing.movement;

import baritone.utils.BlockStateInterface;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.junit.BeforeClass;
import org.junit.Test;
import sun.misc.Unsafe;

import java.lang.reflect.Field;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * 26.4 merged the separate source/flowing fluids into one Fluid with SOURCE and LEVEL properties (and no FALLING).
 * Baritone decides flowing-vs-still with {@code getAmount(fs) != 8}; this pins the 26.3 amounts for every
 * {@link LiquidBlock#LEVEL} so that decision cannot silently change.
 */
public class FluidLevelSemanticsTest {

    @BeforeClass
    public static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    /**
     * A BlockStateInterface that answers every lookup with one state. Allocated without running the constructor,
     * which needs a live player context.
     */
    private static final class UniformBlockStateInterface extends BlockStateInterface {
        private BlockState state;

        private UniformBlockStateInterface() {
            super(null);
            throw new AssertionError("allocated via Unsafe");
        }

        static UniformBlockStateInterface of(BlockState state) {
            try {
                Field f = Unsafe.class.getDeclaredField("theUnsafe");
                f.setAccessible(true);
                UniformBlockStateInterface bsi = (UniformBlockStateInterface) ((Unsafe) f.get(null)).allocateInstance(UniformBlockStateInterface.class);
                bsi.state = state;
                return bsi;
            } catch (ReflectiveOperationException e) {
                throw new RuntimeException(e);
            }
        }

        @Override
        public BlockState get0(int x, int y, int z) {
            return state;
        }
    }

    /** The amount 26.3 reported: source 8, falling (level >= 8) 8, otherwise 8 - level. */
    private static int expectedAmount(int level) {
        return level == 0 || level >= 8 ? 8 : 8 - level;
    }

    private static void checkFluid(Block block) {
        BlockStateInterface stillNeighbours = UniformBlockStateInterface.of(Blocks.STONE.defaultBlockState());
        BlockStateInterface flowingNeighbours = UniformBlockStateInterface.of(block.defaultBlockState().setValue(LiquidBlock.LEVEL, 1));
        for (int level = 0; level <= 15; level++) {
            BlockState state = block.defaultBlockState().setValue(LiquidBlock.LEVEL, level);
            FluidState fs = state.getFluidState();
            String what = block + " level=" + level;
            int expected = expectedAmount(level);
            boolean flowingByAmount = expected != 8;

            assertEquals(what + " isSource", level == 0, fs.isSource());
            assertEquals(what + " isFalling", level >= 8, fs.isFalling());
            assertEquals(what + " FluidState.getAmount", expected, fs.getAmount());
            assertEquals(what + " Fluid.getAmount", expected, fs.getType().getAmount(fs));

            if (block == Blocks.WATER) {
                assertTrue(what, MovementHelper.isWater(state));
                assertTrue(what, !MovementHelper.isLava(state));
                assertEquals(what + " isFlowingWaterFluid", level != 0, MovementHelper.isFlowingWaterFluid(fs));
            } else {
                assertTrue(what, MovementHelper.isLava(state));
                assertTrue(what, !MovementHelper.isWater(state));
                assertTrue(what, !MovementHelper.isFlowingWaterFluid(fs));
            }

            assertEquals(what + " possiblyFlowing", flowingByAmount, MovementHelper.possiblyFlowing(state));
            assertEquals(what + " isFlowing (still neighbours)", flowingByAmount, MovementHelper.isFlowing(0, 64, 0, state, stillNeighbours));
            assertTrue(what + " isFlowing (flowing neighbours)", MovementHelper.isFlowing(0, 64, 0, state, flowingNeighbours));
            // canWalkThroughBlockState's fluid branch is the same `getAmount(fs) != 8` check asserted above; it cannot be
            // called here because it reads Baritone.settings(), whose static init needs a running client.
        }
    }

    @Test
    public void waterLevels() {
        checkFluid(Blocks.WATER);
    }

    @Test
    public void lavaLevels() {
        checkFluid(Blocks.LAVA);
    }
}
