package mindustrytool.features;

import lombok.Getter;

@Getter
public class FeatureCredit {
    private final String project;
    private final String author;
    private final String url;
    private final String descriptionKey;

    public FeatureCredit(String project, String author, String url, String descriptionKey) {
        this.project = project;
        this.author = author;
        this.url = url;
        this.descriptionKey = descriptionKey;
    }
}
