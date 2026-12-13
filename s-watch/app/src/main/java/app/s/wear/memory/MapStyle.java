package app.s.wear.memory;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Builds a MapLibre style from sources Jarvis found at run time. The app ships no map or imagery addresses:
 * the model passes a raster tile URL template (and, if it found one, a vector source with building heights).
 */
public final class MapStyle {
    private MapStyle() {}

    /**
     * @param tiles      raster tile URL template with {z} {x} {y} (https)
     * @param tileSize   256 or 512
     * @param buildings  optional TileJSON or vector tile URL with building footprints, or null
     * @param layer      source-layer holding buildings (for example "building")
     * @param height     feature property with the height in metres (for example "render_height")
     * @param base       feature property with the base height, or null
     * @param extrude    colour of the 3D buildings, #RRGGBB
     * @param ground     background colour while tiles load, #RRGGBB
     */
    public static String build(String tiles, int tileSize, String attribution, String buildings, String layer, String height, String base, String extrude, String ground) throws Exception {
        if (tiles == null || !tiles.startsWith("https://") || !tiles.contains("{z}")) throw new IllegalArgumentException("tiles must be an https URL template with {z}, {x}, {y}");
        JSONObject sources = new JSONObject().put("img", new JSONObject().put("type", "raster").put("tiles", new JSONArray().put(tiles))
                .put("tileSize", tileSize == 512 ? 512 : 256).put("attribution", attribution == null ? "" : attribution));
        JSONArray layers = new JSONArray()
                .put(new JSONObject().put("id", "bg").put("type", "background").put("paint", new JSONObject().put("background-color", ground)))
                .put(new JSONObject().put("id", "img").put("type", "raster").put("source", "img"));
        if (buildings != null && buildings.startsWith("https://") && layer != null && !layer.isEmpty() && height != null && !height.isEmpty()) {
            JSONObject v = new JSONObject().put("type", "vector");
            if (buildings.contains("{z}")) v.put("tiles", new JSONArray().put(buildings)); else v.put("url", buildings);
            sources.put("bld", v);
            JSONArray h = new JSONArray().put("coalesce").put(new JSONArray().put("get").put(height)).put(6);
            JSONArray b = base == null || base.isEmpty() ? null : new JSONArray().put("coalesce").put(new JSONArray().put("get").put(base)).put(0);
            JSONObject paint = new JSONObject().put("fill-extrusion-color", extrude).put("fill-extrusion-opacity", 0.45).put("fill-extrusion-height", h);
            if (b != null) paint.put("fill-extrusion-base", b);
            layers.put(new JSONObject().put("id", "bld").put("type", "fill-extrusion").put("source", "bld").put("source-layer", layer).put("minzoom", 13).put("paint", paint));
        }
        return new JSONObject().put("version", 8).put("sources", sources).put("layers", layers)
                .put("light", new JSONObject().put("anchor", "viewport").put("intensity", 0.35)).toString();
    }
}
