package gcewing.architecture.client.render;

import net.minecraft.util.EnumFacing;

import gcewing.architecture.common.shape.ShapeSymmetry;
import gcewing.architecture.common.tile.TileShape;
import gcewing.architecture.util.Utils;

public class ShapeFacingHelper {

    private final EnumFacing side;

    public double h;
    public double v;

    public ShapeFacingHelper(EnumFacing side) {
        this.side = side;
    }

    public void setVertex(double[] vertex) {
        switch (side) {
            case DOWN, UP -> {
                h = vertex[0];
                v = vertex[2];
            }
            case NORTH, SOUTH -> {
                h = vertex[0];
                v = -vertex[1];
            }
            case EAST, WEST -> {
                h = vertex[2];
                v = -vertex[1];
            }
        }

        if (Utils.almostEquals(h, 0)) {
            h = 0;
        }

        if (Utils.almostEquals(v, 0)) {
            v = 0;
        }
    }

    public static boolean areSideAndTurnEquivalent(TileShape tile, TileShape other) {
        if (tile.side == other.side) return tile.turn == other.turn;
        if (tile.side != Utils.oppositeFacing(other.side)) return false;

        if (tile.shape.symmetry != ShapeSymmetry.Unilateral) return tile.turn == other.turn;

        int mask = (tile.side & 0xE) == 0 ? 3 : 1;
        return tile.turn == (other.turn ^ mask);
    }
}
