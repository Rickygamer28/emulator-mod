package hoenncraft;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * An invisible wall, all of the block or only along some of its sides. It stops people and Pokemon, and nothing else:
 * you see, click and throw right through it.
 */
public final class EdgeBlock extends Block implements SimpleWaterloggedBlock {
    /** The closed sides added up: 1 south, 2 north, 4 west, 8 east. All of them together close the whole block. */
    public static final IntegerProperty WAY = IntegerProperty.create("way", 0, 15);
    public static final BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;
    private static final VoxelShape[] SHAPES = new VoxelShape[16];
    static {
        for (int w = 0; w < 15; w++) SHAPES[w] = Shapes.or(
            (w & 1) != 0 ? Block.box(0, 0, 15, 16, 16, 16) : Shapes.empty(), (w & 2) != 0 ? Block.box(0, 0, 0, 16, 16, 1) : Shapes.empty(),
            (w & 4) != 0 ? Block.box(0, 0, 0, 1, 16, 16) : Shapes.empty(), (w & 8) != 0 ? Block.box(15, 0, 0, 16, 16, 16) : Shapes.empty());
        SHAPES[15] = Shapes.block();
    }

    public EdgeBlock() {
        super(BlockBehaviour.Properties.of().strength(-1, 3600000).noOcclusion().noLootTable().isValidSpawn((s, l, p, t) -> false)
            .isRedstoneConductor((s, l, p) -> false).isSuffocating((s, l, p) -> false).isViewBlocking((s, l, p) -> false));
        registerDefaultState(stateDefinition.any().setValue(WAY, 15).setValue(WATERLOGGED, false));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) { builder.add(WAY, WATERLOGGED); }

    static boolean closes(BlockState state) { return state.getBlock() instanceof EdgeBlock && state.getValue(WAY) == 15; }
    /** Whether whoever is asking is held back. Without anybody in particular, such as when looking for a path, it is a wall. */
    static boolean blocks(CollisionContext context) { return !(context instanceof EntityCollisionContext c) || c.getEntity() == null || c.getEntity() instanceof LivingEntity; }

    @Override protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) { return blocks(context) ? SHAPES[state.getValue(WAY)] : Shapes.empty(); }
    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) { return Shapes.empty(); }
    @Override protected VoxelShape getVisualShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) { return Shapes.empty(); }
    @Override protected RenderShape getRenderShape(BlockState state) { return RenderShape.INVISIBLE; }
    @Override protected boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) { return state.getFluidState().isEmpty(); }
    @Override protected float getShadeBrightness(BlockState state, BlockGetter level, BlockPos pos) { return 1; }
    @Override protected FluidState getFluidState(BlockState state) { return state.getValue(WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(state); }
    @Override protected BlockState updateShape(BlockState state, Direction side, BlockState other, LevelAccessor level, BlockPos pos, BlockPos from) {
        if (state.getValue(WATERLOGGED)) level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
        return super.updateShape(state, side, other, level, pos, from);
    }
}
