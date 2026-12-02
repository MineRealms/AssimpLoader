package cn.minerealms.assimpshowcase.showcase;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.phys.shapes.CollisionContext;
import cn.minerealms.assimploader.collision.MeshCollisionRegistry;
import cn.minerealms.assimploader.collision.MeshCollisionVoxelShapes;
import cn.minerealms.assimpshowcase.rocket.client.RocketShowcaseClient;

public class ShowcaseBlock extends BaseEntityBlock {
    private final ShowcaseModel model;

    public ShowcaseBlock(ShowcaseModel model, Properties properties) {
        super(model.meshCollisionProfile() == null ? properties : properties.dynamicShape());
        this.model = model;
    }

    public ShowcaseModel getModel() { return model; }

    @Override public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return meshShape(level);
    }

    private VoxelShape meshShape(BlockGetter level) {
        var profile = model.meshCollisionProfile();
        if (profile == null) return Shapes.block();
        var boxes = MeshCollisionRegistry.worldBoxes(level, profile);
        return boxes == null ? Shapes.block()
                : MeshCollisionVoxelShapes.get(boxes, .5, 0, .5);
    }

    //? if neoforge {
    /*
    // 1.21 re-abstracted `codec()` on BaseEntityBlock. The block has no persistent state, so a unit
    // codec satisfies the contract without inventing a registry lookup.
    @Override protected com.mojang.serialization.MapCodec<? extends BaseEntityBlock> codec() {
        return com.mojang.serialization.MapCodec.unit(this);
    }
    *///?}

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.ENTITYBLOCK_ANIMATED;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ShowcaseBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide && model == ShowcaseModel.ROCKET_ENGINE
                ? createTickerHelper(type, ShowcaseRegistry.BLOCK_ENTITY.get(), RocketShowcaseClient::tick) : null;
    }
}
