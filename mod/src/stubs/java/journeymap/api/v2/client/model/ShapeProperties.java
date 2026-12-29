package journeymap.api.v2.client.model;

public class ShapeProperties {
    public enum StrokePosition { INSIDE, CENTER, OUTSIDE }
    public ShapeProperties setStrokeColor(int c) { return this; }
    public ShapeProperties setFillColor(int c) { return this; }
    public ShapeProperties setStrokeOpacity(float o) { return this; }
    public ShapeProperties setFillOpacity(float o) { return this; }
    public ShapeProperties setStrokeWidth(float w) { return this; }
    public ShapeProperties setStrokePosition(StrokePosition p) { return this; }
}
