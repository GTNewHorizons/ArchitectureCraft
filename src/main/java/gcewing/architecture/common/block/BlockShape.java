// ------------------------------------------------------------------------------
//
// ArchitectureCraft - ShapeBlock
//
// ------------------------------------------------------------------------------

package gcewing.architecture.common.block;

import static gcewing.architecture.compat.BlockCompatUtils.getBlockHarvestLevel;
import static gcewing.architecture.compat.BlockCompatUtils.getBlockHarvestTool;
import static gcewing.architecture.compat.BlockCompatUtils.getPlayerBreakSpeed;
import static gcewing.architecture.compat.BlockCompatUtils.getWorldBlockState;
import static gcewing.architecture.compat.BlockCompatUtils.getWorldTileEntity;
import static gcewing.architecture.util.Utils.facings;
import static gcewing.architecture.util.Utils.newMovingObjectPosition;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;

import com.gtnewhorizons.liquidlogged.api.IFluidHolder;

import cpw.mods.fml.common.Optional.Interface;
import cpw.mods.fml.common.Optional.Method;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gcewing.architecture.ArchitectureCraft;
import gcewing.architecture.client.render.ShapeFacingHelper;
import gcewing.architecture.common.shape.Shape;
import gcewing.architecture.common.tile.TileShape;
import gcewing.architecture.compat.BlockCompatUtils;
import gcewing.architecture.compat.BlockPos;
import gcewing.architecture.compat.EnumWorldBlockLayer;
import gcewing.architecture.compat.IBlockState;
import gcewing.architecture.compat.IOrientationHandler;
import gcewing.architecture.compat.IProperty;
import gcewing.architecture.compat.Orientation;
import gcewing.architecture.compat.Trans3;
import gcewing.architecture.compat.Vector3;
import gcewing.architecture.legacy.properties.PropertyInteger;
import gcewing.architecture.util.Utils;

@Interface(iface = "com.gtnewhorizons.liquidlogged.api.IFluidHolder", modid = "liquidlogged")
public class BlockShape extends BlockArchitecture<TileShape> implements IFluidHolder {

    protected AxisAlignedBB boxHit;

    public static final IProperty<Integer> LIGHT = PropertyInteger.create("light", 0, 15);

    @Override
    protected void defineProperties() {
        super.defineProperties();
        addProperty(LIGHT);
    }

    @Override
    public int getNumSubtypes() {
        return 16;
    }

    public BlockShape() {
        super(Material.rock, TileShape.class);
    }

    @Override
    public IOrientationHandler getOrientationHandler() {
        return Orientation.orient24WaysByTE;
    }

    @Override
    public boolean isFullCube() {
        return false;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public boolean shouldSideBeRendered(IBlockAccess world, int x, int y, int z, int side) {
        EnumFacing opp = facings[Utils.oppositeFacing(side)];
        int selfX = x + opp.getFrontOffsetX();
        int selfY = y + opp.getFrontOffsetY();
        int selfZ = z + opp.getFrontOffsetZ();

        TileShape tile = (TileShape) world.getTileEntity(selfX, selfY, selfZ);

        TileEntity otherTileEntity = world.getTileEntity(x, y, z);
        if (!(otherTileEntity instanceof TileShape otherTile) || otherTile.shape == null) {
            Block otherBlock = world.getBlock(x, y, z);
            int otherMeta = world.getBlockMetadata(x, y, z);
            if (canMergeWithBlock(tile, otherBlock, otherMeta, otherBlock.getMaterial(), null)) {
                return !BlockCompatUtils.blockFullyCoversSide(otherBlock, opp);
            }

            return super.shouldSideBeRendered(world, x, y, z, side);
        }

        Block otherBlock = otherTile.baseBlockState.getBlock();
        int otherMeta = BlockCompatUtils.getMetaFromBlockState(otherTile.baseBlockState);
        Material otherMaterial = otherBlock.getMaterial();
        Material otherSecondMaterial = otherTile.secondaryBlockState != null
                ? otherTile.secondaryBlockState.getBlock().getMaterial()
                : null;

        boolean canMerge = canMergeWithBlock(tile, otherBlock, otherMeta, otherMaterial, otherSecondMaterial);
        if (!canMerge) return super.shouldSideBeRendered(world, x, y, z, side);

        Trans3 t = otherTile.localToGlobalRotation();
        if (otherTile.shape.kind.coversSideCompletely(opp, otherTile, t)) return false;

        if (!ShapeFacingHelper.areSideAndTurnEquivalent(tile, otherTile)) {
            return super.shouldSideBeRendered(world, x, y, z, side);
        }
        return !otherTile.shape.kind.shapeOutlinesMatch(opp, otherTile, t, tile, tile.localToGlobalRotation());
    }

    private static boolean canMergeWithBlock(TileShape shape, Block otherBlock, int otherMeta, Material otherMaterial,
            Material otherSecondMaterial) {
        Material material = shape.baseBlockState.getBlock().getMaterial();
        Material secondMaterial = shape.secondaryBlockState != null ? shape.secondaryBlockState.getBlock().getMaterial()
                : null;

        boolean isDualMaterial = secondMaterial != null && material != secondMaterial;

        if (isDualMaterial) {
            if (!secondMaterial.isOpaque()) return false;
            else if (!material.isOpaque()) return false;
        }

        // From here out: Is single material or is double opaque material

        boolean isOtherDualMaterial = otherSecondMaterial != null && otherSecondMaterial != otherMaterial;
        boolean isOtherOpaque = otherMaterial.isOpaque()
                && (otherSecondMaterial == null || otherSecondMaterial.isOpaque());

        if (isOtherOpaque != material.isOpaque()) return false;
        if (isOtherOpaque) return true;
        if (isOtherDualMaterial || isDualMaterial || material != otherMaterial) return false;

        // From here out: both are transparent and same single material

        Block block = shape.baseBlockState.getBlock();
        if (block != otherBlock) return false;

        int meta = BlockCompatUtils.getMetaFromBlockState(shape.baseBlockState);

        return meta == otherMeta;
    }

    @Override
    public boolean isSideSolid(IBlockAccess world, BlockPos pos, EnumFacing side) {
        TileEntity te = getWorldTileEntity(world, pos);
        if (!(te instanceof TileShape ts)) return false;
        if (ts.shape == null) return false;
        int collision = ts.shape.collisionMask;
        if ((collision & 0xff00) != 0) return false; // non-cubelet collision format
        // Transform the world-space face direction into shape-local space
        Trans3 t = Trans3.sideTurn(ts.side, ts.turn);
        EnumFacing localFace = t.it(side);
        // Check that all 4 cubelets on the requested face are filled
        // Cubelet bit layout: bit = (x<<0)|(z<<1)|(y<<2), positive axis = 1, negative = 0
        int faceMask;
        switch (localFace) {
            case DOWN:
                faceMask = 0x0f;
                break; // y- : bits 0-3 (i&4==0)
            case UP:
                faceMask = 0xf0;
                break; // y+ : bits 4-7 (i&4!=0)
            case NORTH:
                faceMask = 0x33;
                break; // z- : bits where i&2==0
            case SOUTH:
                faceMask = 0xcc;
                break; // z+ : bits where i&2!=0
            case WEST:
                faceMask = 0x55;
                break; // x- : bits where i&1==0
            case EAST:
                faceMask = 0xaa;
                break; // x+ : bits where i&1!=0
            default:
                return false;
        }
        return (collision & faceMask) == faceMask;
    }

    @Method(modid = "liquidlogged")
    @Override
    public boolean canHoldFluid(IBlockAccess world, int x, int y, int z, int meta, Fluid fluid) {
        TileShape tile = TileShape.get(world, new BlockPos(x, y, z));
        return fluid == FluidRegistry.WATER && tile != null && tile.shape != null && tile.shape != Shape.SquareSE;
    }

    @Method(modid = "liquidlogged")
    @Override
    public boolean isFluidPassable(IBlockAccess world, int x, int y, int z, ForgeDirection side) {
        BlockPos pos = new BlockPos(x, y, z);
        TileShape tile = TileShape.get(world, pos);
        if (side == ForgeDirection.UNKNOWN || tile == null || tile.shape == null || tile.shape == Shape.SquareSE) {
            return false;
        }
        return !tile.shape.kind.coversFluidFace(tile, facings[side.ordinal()], world, pos);
    }

    @Override
    public boolean isOpaqueCube() {
        return false;
    }

    @Override
    public MovingObjectPosition collisionRayTrace(World world, BlockPos pos, Vec3 start, Vec3 end) {
        MovingObjectPosition result = null;
        double nearestDistance = 0;
        IBlockState state = getWorldBlockState(world, pos);
        List<AxisAlignedBB> list = getGlobalCollisionBoxes(world, pos, state, null);
        if (list != null) {
            int n = list.size();
            for (int i = 0; i < n; i++) {
                AxisAlignedBB box = list.get(i);
                MovingObjectPosition mp = box.calculateIntercept(start, end);
                if (mp != null) {
                    mp.subHit = i;
                    double d = start.squareDistanceTo(mp.hitVec);
                    if (result == null || d < nearestDistance) {
                        result = mp;
                        nearestDistance = d;
                    }
                }
            }
        }
        if (result != null) {
            // setBlockBounds(list.get(result.subHit));
            int i = result.subHit;
            boxHit = list.get(i).offset(-pos.getX(), -pos.getY(), -pos.getZ());
            result = newMovingObjectPosition(result.hitVec, result.sideHit, pos);
            result.subHit = i;
        }
        return result;
    }

    @Override
    public void setBlockBoundsBasedOnState(IBlockAccess world, BlockPos pos) {
        if (boxHit != null) {
            TileShape te = TileShape.get(world, pos);
            if (te != null && te.shape.kind.highlightZones()) {
                setBlockBounds(boxHit);
                return;
            }
        }
        IBlockState state = getWorldBlockState(world, pos);
        AxisAlignedBB box = getLocalBounds(world, pos, state, null);
        if (box != null) {
            setBlockBounds(box);
        } else {
            super.setBlockBoundsBasedOnState(world, pos);
        }
    }

    @Override
    public void addCollisionBoxesToList(World world, BlockPos pos, IBlockState state, AxisAlignedBB clip, List result,
            Entity entity) {
        List<AxisAlignedBB> list = getGlobalCollisionBoxes(world, pos, state, entity);
        if (list != null) for (AxisAlignedBB box : list) if (clip.intersectsWith(box)) result.add(box);
    }

    protected List<AxisAlignedBB> getGlobalCollisionBoxes(IBlockAccess world, BlockPos pos, IBlockState state,
            Entity entity) {
        TileShape te = (TileShape) getWorldTileEntity(world, pos);
        if (te != null) {
            Trans3 t = te.localToGlobalTransformation();
            return getCollisionBoxes(te, world, pos, state, t, entity);
        }
        return null;
    }

    protected AxisAlignedBB getLocalBounds(IBlockAccess world, BlockPos pos, IBlockState state, Entity entity) {
        TileShape te = (TileShape) getWorldTileEntity(world, pos);
        if (te != null) {
            Trans3 t = te.localToGlobalTransformation(Vector3.blockCenter);
            return te.shape.kind.getBounds(te, world, pos, state, entity, t);
        }
        return null;
    }

    protected List<AxisAlignedBB> getCollisionBoxes(TileShape te, IBlockAccess world, BlockPos pos, IBlockState state,
            Trans3 t, Entity entity) {
        List<AxisAlignedBB> list = new ArrayList<>();
        te.shape.kind.addCollisionBoxesToList(te, world, pos, state, entity, t, list);
        return list;
    }

    @Override
    public boolean canHarvestBlock(IBlockState state, EntityPlayer player) {
        return true;
    }

    @Override
    protected ArrayList<ItemStack> getDropsFromTileEntity(IBlockAccess world, BlockPos pos, IBlockState state,
            TileEntity te, int fortune) {
        ArrayList<ItemStack> result = new ArrayList<>();
        if (te instanceof TileShape ste) {
            boolean isGlowBlock = this == ArchitectureCraft.content.blockShapeSE;
            ItemStack stack = ste.shape.kind.newStack(ste.shape, ste.baseBlockState, 1, isGlowBlock);
            result.add(stack);
            if (ste.secondaryBlockState != null) {
                stack = ste.shape.kind.newSecondaryMaterialStack(ste.secondaryBlockState);
                result.add(stack);
            }
        }
        return result;
    }

    @Override
    public ItemStack getPickBlock(MovingObjectPosition target, World world, BlockPos pos) {
        TileShape te = TileShape.get(world, pos);
        if (te != null) return te.newItemStack(1);
        else return null;
    }

    public IBlockState getBaseBlockState(IBlockAccess world, BlockPos pos) {
        TileShape te = getTileEntity(world, pos);
        if (te != null) return te.baseBlockState;
        return null;
    }

    @Override
    public float getPlayerRelativeBlockHardness(EntityPlayer player, World world, BlockPos pos) {
        float result = 1.0F;
        IBlockState base = getBaseBlockState(world, pos);
        if (base != null) {
            result = acBlockStrength(base, player, world, pos);
        }
        return result;
    }

    public static float acBlockStrength(IBlockState state, EntityPlayer player, World world, BlockPos pos) {
        float hardness = BlockCompatUtils.getBlockHardness(state.getBlock(), world, pos);
        if (hardness < 0.0F) return 0.0F;
        float strength = getPlayerBreakSpeed(player, state, pos) / hardness;
        if (!acCanHarvestBlock(state, player)) return strength / 100F;
        else return strength / 30F;
    }

    public static boolean acCanHarvestBlock(IBlockState state, EntityPlayer player) {
        Block block = state.getBlock();
        if (block.getMaterial().isToolNotRequired()) return true;
        ItemStack stack = player.inventory.getCurrentItem();
        String tool = getBlockHarvestTool(state);
        if (stack == null || tool == null) return player.canHarvestBlock(block);
        int toolLevel = stack.getItem().getHarvestLevel(stack, tool);
        if (toolLevel < 0) return player.canHarvestBlock(block);
        else return toolLevel >= getBlockHarvestLevel(state);
    }

    @Override
    public IBlockState getParticleState(IBlockAccess world, BlockPos pos) {
        IBlockState base = getBaseBlockState(world, pos);
        if (base != null) return base;
        else return getDefaultState();
    }

    @Override
    public boolean onBlockActivated(World world, BlockPos pos, IBlockState state, EntityPlayer player, EnumFacing side,
            float hitX, float hitY, float hitZ) {
        ItemStack stack = player.inventory.getCurrentItem();
        if (stack != null) {
            TileShape te = TileShape.get(world, pos);
            if (te != null) return te.applySecondaryMaterial(stack, player);
        }
        return false;
    }

    @Override
    public boolean canRenderInLayer(EnumWorldBlockLayer layer) {
        return true;
    }

    @SideOnly(Side.CLIENT)
    @Override
    public float getAmbientOcclusionLightValue() {
        return 1.0f;
    }

    @Override
    public int getLightValue(IBlockAccess world, int x, int y, int z) {
        return this == ArchitectureCraft.content.blockShapeSE ? 15 : 0;
    }

}
