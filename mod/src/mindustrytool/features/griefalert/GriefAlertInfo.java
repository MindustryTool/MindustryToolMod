package mindustrytool.features.griefalert;

import arc.util.Time;

public class GriefAlertInfo {

    public enum Kind {
        REACTOR,
        UNIT_BUILD
    }

    public final Kind kind;

    public final String builderName;

    public final String blockName;

    public final int tileX;

    public final int tileY;

    public final float worldX;

    public final float worldY;

    public final int coreTileX;

    public final int coreTileY;

    public final long timestamp;

    public GriefAlertInfo(String builderName, String blockName, int tileX, int tileY, float worldX, float worldY,
            int coreTileX, int coreTileY) {
        this(Kind.REACTOR, builderName, blockName, tileX, tileY, worldX, worldY, coreTileX, coreTileY);
    }

    public GriefAlertInfo(Kind kind, String builderName, String blockName, int tileX, int tileY, float worldX,
            float worldY, int coreTileX, int coreTileY) {
        this.kind = kind;
        this.builderName = builderName;
        this.blockName = blockName;
        this.tileX = tileX;
        this.tileY = tileY;
        this.worldX = worldX;
        this.worldY = worldY;
        this.coreTileX = coreTileX;
        this.coreTileY = coreTileY;
        this.timestamp = Time.millis();
    }

    public static GriefAlertInfo unitBuild(String builderName, String blockName, int tileX, int tileY, float worldX,
            float worldY) {
        return new GriefAlertInfo(Kind.UNIT_BUILD, builderName, blockName, tileX, tileY, worldX, worldY, 0, 0);
    }
}
