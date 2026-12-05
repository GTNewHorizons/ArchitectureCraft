package gcewing.architecture.client.render.model;

import com.google.gson.annotations.Expose;

import gcewing.architecture.compat.Vector3;

public class ModelFace {

    @Expose
    public int texture;
    @Expose
    double[][] vertices;
    @Expose
    int[][] triangles;
    @Expose
    Vector3 normal;
}
