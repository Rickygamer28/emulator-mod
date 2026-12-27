package hoenncraft;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Two low steps, so that you walk up a slope without jumping. What it looks like hangs from the block above it. */
public final class SlopeBlock extends Block {
    /** Which way it goes up: 0 east, 1 west, 2 north, 3 south. */
    public static final IntegerProperty WAY = IntegerProperty.create("way", 0, 3);
    private static final VoxelShape LOW = Block.box(0, 0, 0, 16, 8, 16);
    private static final VoxelShape[] STEPS = {
        Shapes.or(LOW, Block.box(8, 8, 0, 16, 16, 16)), Shapes.or(LOW, Block.box(0, 8, 0, 8, 16, 16)),
        Shapes.or(LOW, Block.box(0, 8, 0, 16, 16, 8)), Shapes.or(LOW, Block.box(0, 8, 8, 16, 16, 16))};

    public SlopeBlock() {
        super(BlockBehaviour.Properties.of().strength(-1, 3600000).noOcclusion().noLootTable().isSuffocating((s, l, p) -> false).isViewBlocking((s, l, p) -> false));
        registerDefaultState(stateDefinition.any().setValue(WAY, 0));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) { builder.add(WAY); }
    @Override protected RenderShape getRenderShape(BlockState state) { return RenderShape.INVISIBLE; }
    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) { return STEPS[state.getValue(WAY)]; }
    @Override protected boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) { return true; }
    @Override protected float getShadeBrightness(BlockState state, BlockGetter level, BlockPos pos) { return 1; }
}
