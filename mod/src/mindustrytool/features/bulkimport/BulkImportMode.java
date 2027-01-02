package mindustrytool.features.bulkimport;

import arc.Core;
import arc.scene.style.Drawable;
import mindustry.gen.Icon;

public enum BulkImportMode {
    SCHEMATICS("msch", "bulk-import.schematics"),
    MAPS("msav", "bulk-import.maps");

    private final String extension;
    private final String keyPrefix;

    BulkImportMode(String extension, String keyPrefix) {
        this.extension = extension;
        this.keyPrefix = keyPrefix;
    }

    public String extension() {
        return extension;
    }

    public Drawable icon() {
        return this == SCHEMATICS ? Icon.paste : Icon.map;
    }

    public String title() {
        return Core.bundle.get(keyPrefix + ".title");
    }

    public String description() {
        return Core.bundle.get(keyPrefix + ".description");
    }

    public String badge() {
        return Core.bundle.get(keyPrefix + ".badge");
    }

    public String pickerTitle() {
        return Core.bundle.get(keyPrefix + ".picker-title");
    }

    public String emptyMessage() {
        return Core.bundle.get(keyPrefix + ".empty");
    }
}
