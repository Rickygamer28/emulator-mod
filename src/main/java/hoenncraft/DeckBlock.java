package hoenncraft;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** What you stand on when you cross a bridge: so thin that there is room to walk underneath. The model hangs from the block below. */
public final class DeckBlock extends Block {
    private static final VoxelShape THIN = Block.box(0, 14, 0, 16, 16, 16);
    public DeckBlock() { super(BlockBehaviour.Properties.of().strength(-1, 3600000).noOcclusion().noLootTable().isSuffocating((s, l, p) -> false).isViewBlocking((s, l, p) -> false)); }
    @Override protected RenderShape getRenderShape(BlockState state) { return RenderShape.INVISIBLE; }
    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) { return THIN; }
    @Override protected boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) { return true; }
    @Override protected float getShadeBrightness(BlockState state, BlockGetter level, BlockPos pos) { return 1; }
}
