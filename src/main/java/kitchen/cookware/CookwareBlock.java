package kitchen.cookware;

import kitchen.WokBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import vectorwing.farmersdelight.common.block.CookingPotBlock;

public class CookwareBlock extends CookingPotBlock {
    private static final VoxelShape[] SHAPES = new VoxelShape[4];
    static {
        double[][] boxes = {
            {2,0,2,14,1,14},{1,3,1,15,6,2},{1,3,14,15,6,15},
            {1,3,2,2,6,14},{14,3,2,15,6,14},{2,1,2,14,4,3},
            {2,1,13,14,4,14},{2,1,3,3,4,13},{13,1,3,14,4,13},
            {5,5,0,6,6,1},{10,5,0,11,6,1},{5,5,-1,11,6,0},
            {7,4,15,9,6,16},{7,4,16,9,6.75,18},{7,4.8,18,9,7.6,20},
            {7,5.65,20,9,8.4,22},{7,6.5,22,9,9,23.8}
        };
        for (int i = 0; i < 4; i++) {
            VoxelShape shape = Shapes.empty();
            for (double[] b : boxes) {
                shape = Shapes.or(shape, Block.box(b[0], b[1], b[2], b[3], b[4], b[5]));
                double x = b[0], x2 = b[3];
                b[0] = 16 - b[5]; b[3] = 16 - b[2]; b[2] = x; b[5] = x2;
            }
            SHAPES[(i + 2) % 4] = shape;
        }
    }

    private final CookwareSpec spec;

    public CookwareBlock(Properties properties, CookwareSpec spec) {
        super(properties);
        this.spec = spec;
    }

    public CookwareSpec spec() {
        return spec;
    }

    private static VoxelShape oriented(BlockState state) {
        return SHAPES[switch (state.getValue(BlockStateProperties.HORIZONTAL_FACING)) {
            case EAST -> 1;
            case SOUTH -> 2;
            case WEST -> 3;
            default -> 0;
        }];
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new WokBlockEntity(pos, state);
    }

    @Override
    public ItemStack getCloneItemStack(net.minecraft.world.level.LevelReader level, BlockPos pos,
            BlockState state, boolean data) {
        return new ItemStack(this);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return oriented(state);
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return oriented(state);
    }

    @Override
    public MutableComponent getName() {
        return spec.name() != null && !spec.name().isEmpty() ? Component.literal(spec.name()) : super.getName();
    }
}
