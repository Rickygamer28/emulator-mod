package hoenncraft;

import hoenncraft.core.Slope;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** The ground of a slope: low enough steps to walk up without jumping. What it looks like hangs from the block above it. */
public final class SlopeBlock extends Block {
    public static final IntegerProperty FORM = IntegerProperty.create("form", 0, Slope.FORMS.size() - 1);
    private static final VoxelShape[] SHAPES = Slope.FORMS.stream().map(SlopeBlock::shape).toArray(VoxelShape[]::new);
    /** A quarter of the detail of the picture is plenty for feet. */
    private static VoxelShape shape(int[] h) {
        VoxelShape all = Shapes.empty();
        for (int z = 0; z < 8; z += 2) for (int x = 0; x < 8; x += 2) {
            int y = Math.max(Math.max(h[z * 8 + x], h[z * 8 + x + 1]), Math.max(h[z * 8 + x + 8], h[z * 8 + x + 9]));
            if (y > 0) all = Shapes.joinUnoptimized(all, Block.box(x * 2, 0, z * 2, x * 2 + 4, y, z * 2 + 4), BooleanOp.OR);
        }
        return all.optimize();
    }

    public SlopeBlock() {
        super(BlockBehaviour.Properties.of().strength(-1, 3600000).noOcclusion().noLootTable().isSuffocating((s, l, p) -> false).isViewBlocking((s, l, p) -> false));
        registerDefaultState(stateDefinition.any().setValue(FORM, 0));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) { builder.add(FORM); }
    @Override protected RenderShape getRenderShape(BlockState state) { return RenderShape.INVISIBLE; }
    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) { return SHAPES[state.getValue(FORM)]; }
    @Override protected boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) { return true; }
    @Override protected float getShadeBrightness(BlockState state, BlockGetter level, BlockPos pos) { return 1; }
}
