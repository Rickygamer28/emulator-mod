package hoenncraft;

import hoenncraft.core.Art;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** A block that can wear any of 256 pictures from the game file. */
public final class TileBlock extends Block {
    public static final IntegerProperty TILE = IntegerProperty.create("tile", 0, Art.PER_BLOCK - 1);
    private static final VoxelShape FLAT = Block.box(0, 0, 0, 16, 1, 16);
    /** Taller than it looks, like a fence, so nobody can hop over a sign. */
    private static final VoxelShape TALL = Block.box(0, 0, 0, 16, 24, 16);

    private final Art.Family family;

    public TileBlock(Art.Family family) {
        super(properties(family));
        this.family = family;
        registerDefaultState(stateDefinition.any().setValue(TILE, 0));
    }

    private static BlockBehaviour.Properties properties(Art.Family family) {
        BlockBehaviour.Properties p = BlockBehaviour.Properties.of().strength(1.0F).sound(SoundType.GRASS);
        if (family != Art.Family.GROUND) p.noOcclusion();
        if (family == Art.Family.FLAT || family == Art.Family.GRASS || family == Art.Family.OVER) p.noCollission().instabreak();
        return p;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) { builder.add(TILE); }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return family == Art.Family.FLAT ? FLAT : super.getShape(state, level, pos, context);
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        // The picture of the water, or a twig, in the middle of an invisible wall.
        if ((family == Art.Family.FLAT || family == Art.Family.OVER) && closed(level.getBlockState(pos.above()))) return EdgeBlock.blocks(context) ? net.minecraft.world.phys.shapes.Shapes.block() : net.minecraft.world.phys.shapes.Shapes.empty();
        return family == Art.Family.OBJECT ? TALL : super.getCollisionShape(state, level, pos, context);
    }
    private static boolean closed(BlockState above) { return EdgeBlock.closes(above) || above.getBlock() instanceof TileBlock t && t.family == Art.Family.OBJECT; }
}
