package gcewing.architecture.common.shape;

import static gcewing.architecture.compat.Directions.EAST;
import static gcewing.architecture.compat.Directions.NORTH;
import static gcewing.architecture.compat.Directions.SOUTH;
import static gcewing.architecture.compat.Directions.WEST;

import net.minecraft.util.EnumFacing;
import net.minecraft.world.IBlockAccess;

import gcewing.architecture.client.render.ITexture;
import gcewing.architecture.client.render.RenderRoof;
import gcewing.architecture.client.render.target.IRenderTarget;
import gcewing.architecture.common.tile.TileShape;
import gcewing.architecture.compat.BlockPos;
import gcewing.architecture.compat.Trans3;
import gcewing.architecture.compat.Vector3;
import gcewing.architecture.util.Utils;

public class Roof extends ShapeKind {

    // static boolean debugPlacement = true;

    @Override
    public boolean acceptsCladding() {
        return true;
    }

    @Override
    public boolean secondaryDefaultsToBase() {
        return true;
    }

    final static ThreadLocal<RenderRoof> renderRoof = ThreadLocal.withInitial(RenderRoof::new);

    public void renderShape(TileShape te, ITexture[] textures, IRenderTarget target, Trans3 t, IBlockAccess world,
            BlockPos pos, boolean renderBase, boolean renderSecondary) {
        final RenderRoof renderRoof = Roof.renderRoof.get();
        renderRoof.prepare(te, textures, t, target, renderBase, renderSecondary);
        renderRoof.render();
    }

    @Override
    public boolean coversSideCompletely(EnumFacing side, TileShape tile, Trans3 t) {
        EnumFacing localSide = t.it(side);
        switch (tile.shape) {
            case RoofTile, RoofTileSE, SlopeTileA1, SlopeTileA1SE, SlopeTileB1, SlopeTileB1SE, SlopeTileC1, SlopeTileC1SE:
                return localSide == EnumFacing.DOWN || localSide == EnumFacing.SOUTH;

            case SlopeTileA2, SlopeTileA2SE, SlopeTileB2, SlopeTileB2SE, SlopeTileB3, SlopeTileB3SE, SlopeTileC2, SlopeTileC2SE, SlopeTileC3, SlopeTileC3SE, SlopeTileC4, SlopeTileC4SE, RoofOuterCorner, RoofRidge, RoofSmartRidge:
                return localSide == EnumFacing.DOWN;

            case RoofInnerCorner:
                return localSide == EnumFacing.DOWN || localSide == EnumFacing.SOUTH || localSide == EnumFacing.EAST;

            case RoofValley:
                return localSide == EnumFacing.DOWN || localSide == EnumFacing.SOUTH || localSide == EnumFacing.NORTH;

            case RoofSmartValley:
                return localSide != EnumFacing.UP;
        }

        return false;
    }

    @Override
    public boolean shapeOutlinesMatch(EnumFacing side, TileShape tile, Trans3 t, TileShape otherTile, Trans3 otherT) {
        EnumFacing localSide = t.it(side);
        EnumFacing otherLocalSide = otherT.it(side);

        boolean sameSide = tile.side == otherTile.side;
        boolean sameTurn = tile.turn == otherTile.turn;

        // Slope Sides
        if (localSide == EnumFacing.EAST || localSide == EnumFacing.WEST) {
            switch (tile.shape) {
                // Shapes that only merge sideways with themselves
                case SlopeTileA1, SlopeTileA1SE, SlopeTileA2, SlopeTileA2SE, SlopeTileB1, SlopeTileB1SE, SlopeTileB2, SlopeTileB2SE, SlopeTileB3, SlopeTileB3SE, SlopeTileC1, SlopeTileC1SE, SlopeTileC2, SlopeTileC2SE, SlopeTileC3, SlopeTileC3SE, SlopeTileC4, SlopeTileC4SE:
                    return sameSide && sameTurn && tile.shape.isSimilarTo(otherTile.shape);

                // Normal slope can merge with itself and a few other shapes
                case RoofTile, RoofTileSE:
                    switch (otherTile.shape) {
                        case RoofTile, RoofTileSE:
                            return sameSide && sameTurn && tile.shape.isSimilarTo(otherTile.shape);

                        case RoofInnerCorner:
                            return sameSide && localSide == Utils.oppositeFacing(otherLocalSide);

                        case RoofOuterCorner:
                            return sameSide && localSide == otherLocalSide;
                    }
            }
        }

        return false;
    }

    @Override
    public boolean coversFluidFace(TileShape tile, EnumFacing side, IBlockAccess world, BlockPos pos) {
        FaceCoverage coverage = new FaceCoverage(side);
        renderShape(
                tile,
                new ITexture[3],
                coverage,
                tile.localToGlobalTransformation(Vector3.zero),
                world,
                pos,
                true,
                true);
        return coverage.isCovered();
    }

    static {
        Profile.declareOpposite(RoofProfile.Left, RoofProfile.Right);
    }

    @Override
    public Object profileForLocalFace(Shape shape, EnumFacing face) {
        int dir = face.ordinal();
        switch (shape) {
            case RoofTile, RoofOverhang:
                switch (dir) {
                    case EAST:
                        return RoofProfile.Left;
                    case WEST:
                        return RoofProfile.Right;
                }
                break;
            case RoofOuterCorner, RoofOverhangOuterCorner:
                switch (dir) {
                    case SOUTH:
                        return RoofProfile.Left;
                    case WEST:
                        return RoofProfile.Right;
                }
                break;
            case RoofInnerCorner, RoofOverhangInnerCorner:
                switch (dir) {
                    case EAST:
                        return RoofProfile.Left;
                    case NORTH:
                        return RoofProfile.Right;
                }
                break;
            case RoofRidge, RoofSmartRidge, RoofOverhangRidge:
                return RoofProfile.Ridge;
            case RoofValley, RoofSmartValley, RoofOverhangValley:
                return RoofProfile.Valley;
        }
        return RoofProfile.None;
    }

}
