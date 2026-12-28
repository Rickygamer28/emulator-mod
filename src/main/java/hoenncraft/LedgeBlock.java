package hoenncraft;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Sits unseen on top of a ledge: you can jump down over it, but from below it is a wall. */
public final class LedgeBlock extends Block {
    /** Which way it goes down: 0 east, 1 west, 2 north, 3 south, then north-east, north-west, south-east and south-west. */
    public static final IntegerProperty WAY = IntegerProperty.create("way", 0, 7);

    public LedgeBlock() {
        super(BlockBehaviour.Properties.of().strength(-1, 3600000).noOcclusion().noLootTable().isSuffocating((s, l, p) -> false).isViewBlocking((s, l, p) -> false));
        registerDefaultState(stateDefinition.any().setValue(WAY, 0));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) { builder.add(WAY); }
    @Override protected RenderShape getRenderShape(BlockState state) { return RenderShape.INVISIBLE; }
    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) { return Shapes.empty(); }
    @Override protected boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) { return true; }
    @Override protected float getShadeBrightness(BlockState state, BlockGetter level, BlockPos pos) { return 1; }

    @Override protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        if (!(context instanceof EntityCollisionContext c) || !(c.getEntity() instanceof LivingEntity player)) return Shapes.empty();
        // A tile is two blocks wide. Whoever is past its lower edge comes from below.
        double x = player.getX() - (pos.getX() & ~1), z = player.getZ() - (pos.getZ() & ~1);
        boolean east = x >= 2, west = x <= 0, north = z <= 0, south = z >= 2;
        boolean below = switch (state.getValue(WAY)) {
            case 0 -> east; case 1 -> west; case 2 -> north; case 3 -> south;
            case 4 -> north || east; case 5 -> north || west; case 6 -> south || east; default -> south || west;
        };
        return below ? Shapes.block() : Shapes.empty();
    }
}
