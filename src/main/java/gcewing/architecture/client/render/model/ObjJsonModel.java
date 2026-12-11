// ------------------------------------------------------------------------------------------------
//
// Greg's Mod Base for 1.8 - Model
//
// ------------------------------------------------------------------------------------------------

package gcewing.architecture.client.render.model;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;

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
import gcewing.architecture.client.render.ShapeFacingHelper;
import gcewing.architecture.client.render.target.IRenderTarget;
import gcewing.architecture.compat.BlockPos;
import gcewing.architecture.compat.Trans3;
import gcewing.architecture.compat.Vector3;
import gcewing.architecture.util.Utils;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;

public class ObjJsonModel implements IArchitectureModel {

    // Rendering
    @Expose
    public double[] bounds;

    /// Faces read from the .objson file. Separated from the coplanar faces on model load.
    @Expose
    public ModelFace[] faces;

    /**
     * Sides of this model that completely block visibility of the adjacent block, indexed by EnumFacing.
     * If this field is null, it will be generated dynamically using a heuristic approach.
     * This might result in false positives if the model has holes, but its side profile is that of a full block.
     * If that happens, you should define this field manually in the .objson file.
     */
    @Expose
    public boolean[] fullyCoveredSides;

    /**
     * List of faces of this model that are collinear to (lie exactly on the face of) a normal minecraft block's side,
     * indexed by EnumFacing. These are dynamically separated from the list of all faces on model load so that
     * we can perform face culling for each side of the model.
     */
    private ModelFace[][] blockGridCoplanarFaces;

    /**
     * A list of indexes into outlineShapes for each coplanar side of this model. Used for face culling when comparing
     * the side profiles of two model blocks. If their side index is the same it means that both touching sides have
     * the same shape, and can be culled if their rotations allow so.
     * If a side's index is -1 then that side will not match any outlines, either because the model has zero
     * faces on that particular side or because it is already marked as a fully covered side via fullyCoveredSides.
     */
    public int[] coplanarOutlineShapeIndexes;

    /**
     * List of known distinct outlines from all models.
     * ---
     * A note on the depth of the list: Outline -> List of Perimeters, Perimeter -> List of 2D Vertices,
     * 2D Vertex -> list of H, V (horizontal, vertical) coords, generated from X, Y, Z by removing the collinear axis.
     * ---
     * Used on the model's first load to determine if that side's outline matches another previously seen one.
     * After the model faces get their face outline ids assigned, comparisons are done using
     * coplanarOutlineShapeIndexes instead, which only compares the id instead of trying to match the entire outline.
     */
    private static final ObjectArrayList<double[][][]> outlineShapes = new ObjectArrayList<>();

    // Collision
    @Expose
    public double[][] boxes;

    private static final ModelFace[] emptyFaces = new ModelFace[0];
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
        faces = nonCoplanar.isEmpty() ? emptyFaces : nonCoplanar.toArray(new ModelFace[0]);

        blockGridCoplanarFaces = new ModelFace[Utils.facings.length][];
        coplanarOutlineShapeIndexes = new int[Utils.facings.length];
        for (int i = 0; i < blockGridCoplanarFaces.length; i++) {
            EnumFacing side = Utils.facings[i];

            ModelFace[] coplanarFaces = coplanarMap.containsKey(side) ? coplanarMap.get(side).toArray(new ModelFace[0])
                    : emptyFaces;

            blockGridCoplanarFaces[i] = coplanarFaces;
            coplanarOutlineShapeIndexes[i] = fullyCoveredSides[i] ? -1 : getSidePerimeterIndex(coplanarFaces, side);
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

    private static int getSidePerimeterIndex(ModelFace[] faces, EnumFacing side) {
        if (faces == null || faces.length == 0) {
            return -1;
        }

        List<double[][]> faceOutline = new ArrayList<>(faces.length);
        for (ModelFace face : faces) {
            List<double[]> perimeter = getFacePerimeter(face, side);

            if (perimeter == null || perimeter.size() < 3) {
                return -1;
            }

            faceOutline.add(perimeter.toArray(new double[0][0]));
        }

        for (int i = 0; i < outlineShapes.size(); i++) {
            if (compareOutlines(outlineShapes.get(i), faceOutline)) {
                return i;
            }
        }

        double[][][] newFaceOutline = faceOutline.toArray(new double[0][][]);

        synchronized (outlineShapes) {
            outlineShapes.add(newFaceOutline);
            return outlineShapes.size() - 1;
        }
    }

    private static List<double[]> getFacePerimeter(ModelFace face, EnumFacing side) {
        int[][] tris = face.triangles;
        if (tris == null || tris.length == 0 || face.vertices == null || face.vertices.length == 0) {
            return null;
        }

        // Count edge connections from the existing face triangles.
        // The perimeter is composed entirely of edges that appear exactly once.
        int[][] connectionMatrix = new int[face.vertices.length - 1][face.vertices.length];
        for (int[] tri : tris) {
            for (int i = 0; i < tri.length; i++) {
                int vert = tri[i];
                int other = tri[(i + 1) % tri.length];
                if (vert == other) break;
                if (vert > other) {
                    int temp = vert;
                    vert = other;
                    other = temp;
                }
                connectionMatrix[vert][other]++;
            }
        }

        Queue<int[]> perimeterEdges = new ArrayDeque<>();
        for (int i = 0; i < connectionMatrix.length; i++) {
            for (int j = i + 1; j < connectionMatrix[i].length; j++) {
                if (connectionMatrix[i][j] == 1) {
                    perimeterEdges.add(new int[] { i, j });
                }
            }
        }

        if (perimeterEdges.isEmpty()) {
            ArchitectureCraft.log.error("Error during face perimeter detection: Face has no edges!");
            return null;
        }

        // Chain together the list of connected vertices (like a game of dominoes)
        Deque<Integer> orderedPerimeter = new ArrayDeque<>();
        while (perimeterEdges.peek() != null) {
            int[] edge = perimeterEdges.remove();
            if (orderedPerimeter.isEmpty()) {
                orderedPerimeter.addFirst(edge[0]);
                orderedPerimeter.addLast(edge[1]);
                continue;
            }

            int head = orderedPerimeter.getFirst();
            if (edge[0] == head) {
                orderedPerimeter.addFirst(edge[1]);
                continue;
            }
            if (edge[1] == head) {
                orderedPerimeter.addFirst(edge[0]);
                continue;
            }

            int tail = orderedPerimeter.getLast();
            if (edge[0] == tail) {
                orderedPerimeter.addLast(edge[1]);
                continue;
            }
            if (edge[1] == tail) {
                orderedPerimeter.addLast(edge[0]);
                continue;
            }

            if (perimeterEdges.isEmpty()) {
                ArchitectureCraft.log.error("Error during face perimeter detection: Found invalid edge!");
                return null;
            }

            // Edge does not fit into the chain (yet), re-insert into the queue to check again later.
            perimeterEdges.add(edge);
        }

        if (orderedPerimeter.size() <= 3 || !orderedPerimeter.getFirst().equals(orderedPerimeter.getLast())) {
            ArchitectureCraft.log.error("Error during face perimeter detection: Found incomplete face!");
            return null;
        }
        orderedPerimeter.removeLast();

        // Convert the list of 3D vertices into 2D H,V coordinates
        ShapeFacingHelper helper = new ShapeFacingHelper(side);

        double minH = Double.MAX_VALUE;
        double minV = Double.MAX_VALUE;
        int firstVertex = -1;

        // Find the starting vertex (the one with the lowest V coordinate, picking the lowest H if there's a draw)
        // This is required for correctly comparing perimeters later
        int[] perimeterVertices = new int[orderedPerimeter.size()];
        for (int i = 0; i < perimeterVertices.length; i++) {
            int vertex = orderedPerimeter.removeFirst();
            perimeterVertices[i] = vertex;
            helper.setVertex(face.vertices[vertex]);
            if (helper.v < minV || (helper.v == minV && helper.h < minH)) {
                firstVertex = i;
                minV = helper.v;
                minH = helper.h;
            }
        }

        int vertIndex = perimeterVertices[(firstVertex + 1) % perimeterVertices.length];
        helper.setVertex(face.vertices[vertIndex]);
        double nextH = helper.h;

        int prevIndex = firstVertex - 1;
        if (prevIndex < 0) {
            prevIndex = perimeterVertices.length - 1;
        }

        vertIndex = perimeterVertices[prevIndex];
        helper.setVertex(face.vertices[vertIndex]);
        double prevH = helper.h;

        // Select the direction with which to sample the list. Used along the starting vertex to ensure that
        // faces with the same shape but different orientations get mapped to the same perimeter.
        int direction = prevH > nextH ? -1 : 1;

        List<double[]> res = new ArrayList<>(perimeterVertices.length);
        int i = firstVertex;
        int count = 0;
        while (count < perimeterVertices.length) {
            helper.setVertex(face.vertices[perimeterVertices[i]]);
            double[] point = new double[] { helper.h, helper.v };

            // Remove collinear midpoints from the final perimeter
            if (res.size() >= 2 && isMidPointCollinear(res.get(res.size() - 2), res.get(res.size() - 1), point)) {
                res.set(res.size() - 1, point);
            } else {
                res.add(point);
            }

            i += direction;
            if (i < 0) {
                i = perimeterVertices.length + i;
            }
            i = i % perimeterVertices.length;
            count++;
        }

        return res;
    }

    private static boolean compareOutlines(double[][][] known, List<double[][]> candidate) {
        if (known.length != candidate.size()) return false;

        boolean[] matchedPerimeters = new boolean[known.length];

        perimeterSearch: for (double[][] candidatePerimeter : candidate) {
            for (int j = 0; j < known.length; j++) {
                if (matchedPerimeters[j]) continue;
                double[][] knownPerimeter = known[j];
                if (comparePerimeters(knownPerimeter, candidatePerimeter)) {
                    matchedPerimeters[j] = true;
                    continue perimeterSearch;
                }
            }
            return false;
        }
        return true;
    }

    private static boolean comparePerimeters(double[][] known, double[][] candidate) {
        if (known.length != candidate.length) return false;
        for (int i = 0; i < candidate.length; i++) {
            if (!(Utils.almostEquals(known[i][0], candidate[i][0])
                    && Utils.almostEquals(known[i][1], candidate[i][1]))) {
                return false;
            }
        }
        return true;
    }

    private static boolean isMidPointCollinear(double[] a, double[] mid, double[] b) {
        double distAB = getDistance2D(a, b);
        double distAMid = getDistance2D(a, mid);
        double distMidB = getDistance2D(mid, b);

        return Utils.almostEquals(distAB, distAMid + distMidB);
    }

    private static double getDistance2D(double[] a, double[] b) {
        return Math.sqrt(Math.pow(a[0] - b[0], 2) + Math.pow(a[1] - b[1], 2));
    }
}
