// ------------------------------------------------------
//
// ArchitectureCraft - Shape rendering dispatcher
//
// ------------------------------------------------------

package gcewing.architecture.client.render;

import static gcewing.architecture.compat.BlockCompatUtils.blockCanRenderInLayer;
import static gcewing.architecture.compat.BlockCompatUtils.getMetaFromBlockState;
import static gcewing.architecture.compat.BlockCompatUtils.getSpriteForBlockState;

import net.minecraft.block.Block;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;

import gcewing.architecture.ArchitectureCraft;
import gcewing.architecture.client.render.target.IRenderTarget;
import gcewing.architecture.client.texture.ArchitectureTexture;
import gcewing.architecture.common.tile.TileShape;
import gcewing.architecture.compat.BlockPos;
import gcewing.architecture.compat.EnumWorldBlockLayer;
import gcewing.architecture.compat.IBlockState;
import gcewing.architecture.compat.Trans3;

public class ShapeRenderDispatch implements ICustomRenderer {

    // Cannot have any per-render state, because it may be
    // called from more than one thread.

    @Override
    public void renderBlock(IBlockAccess world, BlockPos pos, IBlockState state, IRenderTarget target,
            EnumWorldBlockLayer layer, Trans3 t) {
        TileShape te = TileShape.get(world, pos);
        if (te != null) {
            Trans3 t2 = t.t(te.localToGlobalRotation());
            boolean renderBase = te.baseBlockState != null
                    && blockCanRenderInLayer(te.baseBlockState.getBlock(), layer);
            boolean renderSecondary = te.secondaryBlockState != null
                    && blockCanRenderInLayer(te.secondaryBlockState.getBlock(), layer);
            renderShapeTE(te, target, t2, world, pos, renderBase, renderSecondary);
        }
    }

    @Override
    public void renderItemStack(ItemStack stack, IRenderTarget target, Trans3 t) {
        TileShape te = new TileShape();
        te.readFromItemStack(stack);
        renderShapeTE(
                te,
                target,
                t.t(Trans3.sideTurn(0, 3)),
                null,
                null,
                te.baseBlockState != null,
                te.secondaryBlockState != null);
    }

    protected void renderShapeTE(TileShape te, IRenderTarget target, Trans3 t, IBlockAccess world, BlockPos pos,
            boolean renderBase, boolean renderSecondary) {
        if (te.shape != null && (renderBase || renderSecondary)) {
            IBlockState base = te.baseBlockState;
            if (base != null) {
                IIcon icon = getSpriteForBlockState(base);
                IIcon icon2 = getSpriteForBlockState(te.secondaryBlockState);

                if (icon != null) {
                    ITexture[] textures = new ITexture[4];
                    if (renderBase) {
                        textures[0] = ArchitectureTexture
                                .fromSpriteAndBlockPlusMeta(icon, base.getBlock(), getMetaFromBlockState(base));
                        textures[0] = checkBlendAndEmissive(base, textures[0]);
                        textures[1] = textures[0].projected();
                    }
                    if (renderSecondary) {
                        if (icon2 != null) {
                            textures[2] = ArchitectureTexture.fromSpriteAndBlockPlusMeta(
                                    icon2,
                                    te.secondaryBlockState.getBlock(),
                                    getMetaFromBlockState(te.secondaryBlockState));
                            textures[2] = checkBlendAndEmissive(te.secondaryBlockState, textures[2]);
                            textures[3] = textures[2].projected();
                        } else renderSecondary = false;
                    }
                    if (renderBase && te.shape.kind.secondaryDefaultsToBase()) {
                        if (icon2 == null || (te.secondaryBlockState != null
                                && te.secondaryBlockState.getBlock().getRenderBlockPass() != 0)) {
                            textures[2] = textures[0];
                            textures[3] = textures[1];
                            renderSecondary = renderBase;
                        }
                    }
                    te.shape.kind.renderShape(te, textures, target, t, world, pos, renderBase, renderSecondary);
                }
            }
        }
    }

    public static ITexture checkBlendAndEmissive(IBlockState blockState, ITexture texture) {
        Block block = blockState.getBlock();
        int meta = getMetaFromBlockState(blockState);

        int blendColor = block.getRenderColor(meta);
        boolean needsBlending = (blendColor & 0xFFFFFF) != 0xFFFFFF;

        if (needsBlending) {
            double r = ((blendColor & 0xFF0000) >> 16) / 255.0;
            double g = ((blendColor & 0xFF00) >> 8) / 255.0;
            double b = (blendColor & 0xFF) / 255.0;
            texture = texture.colored(r, g, b);
        }

        if (blockAndMetaNeedsEmissive(block, meta)) texture = texture.emissive();

        return texture;
    }

    static boolean blockAndMetaNeedsEmissive(Block block, int meta) {
        return ArchitectureCraft.client.isBlockAndMetaEmissive(block, meta);
    }
}
