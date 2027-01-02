package mindustrytool.features;

import arc.input.KeyBind;
import arc.scene.style.Drawable;
import arc.util.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import lombok.Getter;

@Getter
public class FeatureMetadata {
    private final String id;
    private final Drawable icon;
    private final int order;
    private final boolean enabledByDefault;
    private final boolean quickAccessByDefault;
    private final boolean development;
    private final boolean displayGroup;
    private final boolean ai;
    private final Optional<KeyBind> keybind;
    private final List<FeatureCredit> credits;

    private FeatureMetadata(
            String id,
            Drawable icon,
            int order,
            boolean enabledByDefault,
            boolean quickAccessByDefault,
            boolean development,
            boolean displayGroup,
            boolean ai,
            @Nullable KeyBind keybind,
            List<FeatureCredit> credits) {
        this.id = id;
        this.icon = icon;
        this.order = order;
        this.enabledByDefault = enabledByDefault;
        this.quickAccessByDefault = quickAccessByDefault;
        this.development = development;
        this.displayGroup = displayGroup;
        this.ai = ai;
        this.keybind = Optional.ofNullable(keybind);
        this.credits = Collections.unmodifiableList(new ArrayList<>(credits));
    }

    public boolean isQuickAccess() {
        return isQuickAccessByDefault();
    }

    public int getOrder() {
        if (development) {
            return Integer.MAX_VALUE;
        }
        return order;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private String id;
        private Drawable icon = null;
        private int order = 0;
        private boolean enabledByDefault = true;
        private boolean quickAccessByDefault = false;
        private boolean development = false;
        private boolean displayGroup = false;
        private boolean ai = false;
        private @Nullable KeyBind keybind = null;
        private final List<FeatureCredit> credits = new ArrayList<>();

        public Builder id(String id) {
            this.id = id;
            return this;
        }

        public Builder icon(Drawable icon) {
            this.icon = icon;
            return this;
        }

        public Builder order(int order) {
            this.order = order;
            return this;
        }

        public Builder enabledByDefault(boolean enabledByDefault) {
            this.enabledByDefault = enabledByDefault;
            return this;
        }

        public Builder quickAccessByDefault(boolean quickAccessByDefault) {
            this.quickAccessByDefault = quickAccessByDefault;
            return this;
        }

        public Builder quickAccess(boolean quickAccess) {
            return quickAccessByDefault(quickAccess);
        }

        public Builder development(boolean development) {
            this.development = development;
            return this;
        }

        public Builder displayGroup(boolean displayGroup) {
            this.displayGroup = displayGroup;
            return this;
        }

        public Builder ai(boolean ai) {
            this.ai = ai;
            return this;
        }

        public Builder keybind(KeyBind keybind) {
            this.keybind = keybind;
            return this;
        }

        public Builder credit(String project, String author, String url, String descriptionKey) {
            this.credits.add(new FeatureCredit(project, author, url, descriptionKey));
            return this;
        }

        public FeatureMetadata build() {
            if (id == null)
                throw new IllegalStateException("ID is required");

            if (icon == null) {
                throw new IllegalStateException("Icon is required");
            }

            return new FeatureMetadata(id, icon, order, enabledByDefault, quickAccessByDefault, development, displayGroup,
                    ai, keybind, credits);
        }
    }
}
