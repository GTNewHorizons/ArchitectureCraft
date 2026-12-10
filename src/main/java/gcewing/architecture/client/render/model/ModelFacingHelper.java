package gcewing.architecture.client.render.model;

import net.minecraft.util.EnumFacing;

import gcewing.architecture.util.Utils;

public class ModelFacingHelper {

    private final EnumFacing side;

    public double h;
    public double v;

    public ModelFacingHelper(EnumFacing side) {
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
}
