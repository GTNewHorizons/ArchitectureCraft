// ------------------------------------------------------------------------------------------------
//
// Greg's Mod Base for 1.8 - Model
//
// ------------------------------------------------------------------------------------------------

package gcewing.architecture.client.render.model;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.IBlockAccess;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.annotations.Expose;

import gcewing.architecture.ArchitectureCraft;
import gcewing.architecture.client.render.ITexture;
import gcewing.architecture.client.render.target.IRenderTarget;
import gcewing.architecture.compat.BlockPos;
import gcewing.architecture.compat.Trans3;
import gcewing.architecture.compat.Vector3;
import gcewing.architecture.util.Utils;
import it.unimi.dsi.fastutil.objects.Object2ObjectArrayMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;

public class ObjJsonModel implements IArchitectureModel {

    // Rendering
    @Expose
    public double[] bounds;
    @Expose
    public ModelFace[] faces;

    /// Sides of this model that completely block visibility of the adjacent block.
    /// If this field is null, it will be generated dynamically using a heuristic approach.
    /// This might fail if the model has holes, in which you should define this field manually in the .objson file.
    /// The array follows the order of EnumFacing. If a face is not present in the array it is considered false.
    @Expose
    public boolean[] fullyCoveredSides;

    private ModelFace[][] blockGridCoplanarFaces;

    // Collision
    @Expose
    public double[][] boxes;

    private static final ModelFace[] empty = new ModelFace[0];
    private static final Gson gson = new GsonBuilder().excludeFieldsWithoutExposeAnnotation().create();

    public static ObjJsonModel fromResource(ResourceLocation location) {
        // Can't use resource manager because this needs to work on the server
        String path = String.format("/assets/%s/%s", location.getResourceDomain(), location.getResourcePath());
        InputStream in = ObjJsonModel.class.getResourceAsStream(path);
        if (in == null) throw new RuntimeException(String.format("Cannot find resource %s", path));
        ObjJsonModel model = gson.fromJson(new InputStreamReader(in), ObjJsonModel.class);
        model.prepare(path);
        return model;
    }

    public AxisAlignedBB getBounds() {
        return AxisAlignedBB.getBoundingBox(bounds[0], bounds[1], bounds[2], bounds[3], bounds[4], bounds[5]);
    }

    void prepare(String path) {
        Map<EnumFacing, List<ModelFace>> coplanarMap = new HashMap<>(Utils.facings.length);
        List<ModelFace> nonCoplanar = new ArrayList<>(faces.length);

        for (int faceIdx = 0; faceIdx < faces.length; faceIdx++) {
            ModelFace face = faces[faceIdx];

            // Filter only valid triangles and calculate face normal
            List<int[]> validTriangles = new ArrayList<>(face.triangles.length);

            double[][] point = face.vertices;
            for (int triIdx = 0; triIdx < face.triangles.length; triIdx++) {
                int[] tri = face.triangles[triIdx];
                Vector3 normal = Vector3.unit(
                        Vector3.sub(point[tri[1]], point[tri[0]]).cross(Vector3.sub(point[tri[2]], point[tri[0]])));
                if (normal.lengthSqr() == 0) {
                    ArchitectureCraft.log.warn(
                            "Bad 3D geometry: Triangle #{} of Face #{} from model {} is collinear and will be removed.",
                            triIdx,
                            faceIdx,
                            path);
                    continue;
                }

                if (face.normal == null) {
                    face.normal = normal;
                }

                validTriangles.add(tri);
            }

            if (validTriangles.isEmpty()) {
                ArchitectureCraft.log.warn(
                        "Bad 3D geometry: Face #{} from model {} has no valid triangles and will not be rendered",
                        faceIdx,
                        path);
                continue;
            }

            face.triangles = validTriangles.toArray(new int[0][]);

            // Separate faces that are coplanar to the block grid from the others (for culling own faces)
            EnumFacing coplanarTo = getCoplanarFacing(face);
            if (coplanarTo == null) {
                nonCoplanar.add(face);
                continue;
            }

            if (!coplanarMap.containsKey(coplanarTo)) {
                coplanarMap.put(coplanarTo, new ArrayList<>());
            }

            coplanarMap.get(coplanarTo).add(face);
        }

        // Prepare / generate covered sides before overwriting face array (for culling adjacent blocks)
        if (fullyCoveredSides == null) {
            generateCoveredSides();
        } else if (fullyCoveredSides.length != Utils.facings.length) {
            boolean[] coveredSides = new boolean[Utils.facings.length];
            System.arraycopy(
                    fullyCoveredSides,
                    0,
                    coveredSides,
                    0,
                    Math.min(coveredSides.length, fullyCoveredSides.length));
            fullyCoveredSides = coveredSides;
        }

        // Keep only valid faces
        faces = nonCoplanar.isEmpty() ? empty : nonCoplanar.toArray(new ModelFace[0]);

        blockGridCoplanarFaces = new ModelFace[Utils.facings.length][];
        for (int i = 0; i < blockGridCoplanarFaces.length; i++) {
            blockGridCoplanarFaces[i] = coplanarMap.containsKey(Utils.facings[i])
                ? coplanarMap.get(Utils.facings[i]).toArray(new ModelFace[0])
                : empty;
        }
    }

    public void addBoxesToList(Trans3 t, List list) {
        if (boxes == null || boxes.length == 0) {
            addBoxToList(bounds, t, list);
            return;
        }

        for (double[] box : boxes) {
            addBoxToList(box, t, list);
        }
    }

    protected void addBoxToList(double[] b, Trans3 t, List list) {
        t.addBox(b[0], b[1], b[2], b[3], b[4], b[5], list);
    }

    public void render(Trans3 t, IRenderTarget renderer, IBlockAccess world, BlockPos pos, ITexture... textures) {
        for (ModelFace face : faces) {
            renderFace(t, renderer, face, textures);
        }

        if (world == null || pos == null) {
            for (ModelFace[] faces : blockGridCoplanarFaces) {
                for (ModelFace face : faces) {
                    renderFace(t, renderer, face, textures);
                }
            }
            return;
        }

        Block block = world.getBlock(pos.x, pos.y, pos.z);

        for (int i = 0; i < Utils.facings.length; i++) {
            EnumFacing worldSide = Utils.facings[i];
            int sideX = pos.x + worldSide.getFrontOffsetX();
            int sideY = pos.y + worldSide.getFrontOffsetY();
            int sideZ = pos.z + worldSide.getFrontOffsetZ();

            if (!block.shouldSideBeRendered(world, sideX, sideY, sideZ, i)) continue;
            // TODO test for other mode geometry match (think more)

            EnumFacing localSide = t.it(worldSide);
            ModelFace[] faces = blockGridCoplanarFaces[localSide.ordinal()];
            if (faces == null) continue;
            for (ModelFace face : faces) {
                renderFace(t, renderer, face, textures);
            }
        }
    }

    public void emitGeometry(Trans3 t, IRenderTarget target) {
        for (ModelFace face : faces) emitFace(face, t, target);

        for (ModelFace[] gridFaces : blockGridCoplanarFaces) {
            for (ModelFace gridFace : gridFaces) emitFace(gridFace, t, target);
        }
    }

    private void renderFace(Trans3 t, IRenderTarget renderer, ModelFace face, ITexture[] textures) {
        int k = face.texture;
        if (k >= textures.length) k = textures.length - 1;
        ITexture tex = textures[k];
        if (tex != null) {
            renderer.setTexture(tex);
            emitFace(face, t, renderer);
        }
    }

    private void emitFace(ModelFace face, Trans3 t, IRenderTarget target) {
        for (int[] triangle : face.triangles) {
            target.beginTriangle();
            for (int index : triangle) {
                double[] vertex = face.vertices[index];
                target.setNormal(t.v(vertex[3], vertex[4], vertex[5]));
                target.addVertex(t.p(vertex[0], vertex[1], vertex[2]), vertex[6], vertex[7]);
            }
            target.endFace();
        }
    }

    private void generateCoveredSides() {
        fullyCoveredSides = new boolean[Utils.facings.length];

        // List of the 8 {x, y, z} vertexes of a normal block (where {0, 0, 0} is the center)
        double[][] corners = { { -.5, -.5, -.5 }, { -.5, -.5, .5 }, { -.5, .5, -.5 }, { -.5, .5, .5 }, { .5, -.5, -.5 },
                { .5, -.5, .5 }, { .5, .5, -.5 }, { .5, .5, .5 } };

        // List of the 12 edges {x, y} of a normal block, where x and y are indexes to elements in the list of corners
        int[][] fullBlockEdges = { { 0, 1 }, { 0, 2 }, { 0, 4 }, { 1, 3 }, { 1, 5 }, { 2, 3 }, { 2, 6 }, { 3, 7 },
                { 4, 5 }, { 4, 6 }, { 5, 7 }, { 6, 7 } };

        // List of the 6 sides {a, b, c, d} of a normal block, where a, b, c and d are indexes
        // to elements in the list of edges
        int[][] sides = { { 0, 2, 4, 8 }, { 5, 6, 7, 11 }, { 1, 2, 6, 9 }, { 3, 4, 7, 10 }, { 0, 1, 3, 5 },
                { 8, 9, 10, 11 } };

        boolean[] coveredEdges = new boolean[fullBlockEdges.length];

        edgeLoop: for (int i = 0; i < fullBlockEdges.length; i++) {
            int[] edge = fullBlockEdges[i];
            for (ModelFace face : faces) {
                if (faceContainsEdge(face, corners[edge[0]], corners[edge[1]])) {
                    coveredEdges[i] = true;
                    continue edgeLoop;
                }
            }
        }

        sideLoop: for (int side = 0; side < sides.length; side++) {
            int[] edges = sides[side];
            for (int edgeIndex : edges) {
                if (!coveredEdges[edgeIndex]) continue sideLoop;
            }
            fullyCoveredSides[side] = true;
        }
    }

    private static boolean faceContainsEdge(ModelFace face, double[] a, double[] b) {
        for (int[] triangle : face.triangles) {
            for (int i = 0; i < triangle.length; i++) {
                double[] vertA = face.vertices[triangle[i]];
                double[] vertB = face.vertices[triangle[(i + 1) % triangle.length]];

                if ((compareVertices(a, vertA) && compareVertices(b, vertB))
                        || (compareVertices(a, vertB) && compareVertices(b, vertA))) {
                    return true;
                }
            }
        }

        return false;
    }

    private static boolean compareVertices(double[] a, double[] b) {
        return Utils.almostEquals(a[0], b[0]) && Utils.almostEquals(a[1], b[1]) && Utils.almostEquals(a[2], b[2]);
    }

    /// Returns the EnumFacing of the block grid plane with which this face is coplanar with.
    /// Returns null if this face is not coplanar to any of the 6 block grid facings.
    private static EnumFacing getCoplanarFacing(ModelFace face) {
        EnumFacing side = getFaceAlignedAxis(face);
        if (side == null) return null;

        double xOff = side.getFrontOffsetX() * 0.5;
        double yOff = side.getFrontOffsetY() * 0.5;
        double zOff = side.getFrontOffsetZ() * 0.5;

        for (double[] vert : face.vertices) {
            if (xOff != 0 && !Utils.almostEquals(vert[0], xOff)) return null;
            if (yOff != 0 && !Utils.almostEquals(vert[1], yOff)) return null;
            if (zOff != 0 && !Utils.almostEquals(vert[2], zOff)) return null;
        }

        return side;
    }

    private static EnumFacing getFaceAlignedAxis(ModelFace face) {
        double xDot = face.normal.dot(Vector3.unitX);
        if (Utils.almostEquals(Math.abs(xDot), 1.0)) return xDot > 0 ? EnumFacing.WEST : EnumFacing.EAST;

        double yDot = face.normal.dot(Vector3.unitY);
        if (Utils.almostEquals(Math.abs(yDot), 1.0)) return yDot > 0 ? EnumFacing.UP : EnumFacing.DOWN;

        double zDot = face.normal.dot(Vector3.unitZ);
        if (Utils.almostEquals(Math.abs(zDot), 1.0)) return zDot > 0 ? EnumFacing.SOUTH : EnumFacing.NORTH;

        return null;
    }
}
