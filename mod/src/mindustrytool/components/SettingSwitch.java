package mindustrytool.components;

import static solim.UI.*;

import arc.graphics.Color;
import mindustrytool.components.WebStyles.Colors;
import solim.core.Component;
import solim.reactive.Readable;

public final class SettingSwitch {

    private static final float TRACK_WIDTH = unit(11f);
    private static final float TRACK_HEIGHT = unit(6f);
    private static final float TRACK_PADDING = unit(1f);
    private static final float KNOB_SIZE = unit(4f);
    private static final int PILL_RADIUS = unit(3);
    private static final int KNOB_RADIUS = unit(2);

    private SettingSwitch() {
    }

    public static Component of(String label, Readable<Boolean> checked, Runnable onToggle) {
        Readable<Color> trackColor = checked.map(on -> Boolean.TRUE.equals(on) ? Colors.PRIMARY : Colors.SECONDARY);
        Readable<Color> borderColor = checked.map(on -> Boolean.TRUE.equals(on)
                ? Colors.PRIMARY_HOVER
                : Colors.BORDER_INPUT);
        Readable<Color> leftKnobColor = checked.map(on -> Boolean.TRUE.equals(on) ? Color.clear : Colors.GHOST_FG);
        Readable<Color> rightKnobColor = checked.map(on -> Boolean.TRUE.equals(on) ? Color.white : Color.clear);

        return row().props(growX(), center(), gap(unit(2)), onClick(onToggle)).children(() -> {
            text(label).props(color(Colors.GHOST_FG), growX(), left(), textWrap(true));
            row()
                    .name("setting-switch-track")
                    .props(
                            width(TRACK_WIDTH),
                            height(TRACK_HEIGHT),
                            prefWidth(TRACK_WIDTH),
                            prefHeight(TRACK_HEIGHT),
                            minWidth(TRACK_WIDTH),
                            padding(TRACK_PADDING),
                            center(),
                            rounded(PILL_RADIUS, trackColor),
                            border(1f, borderColor))
                    .children(() -> {
                        card()
                                .name("setting-switch-knob-off")
                                .props(
                                        size(KNOB_SIZE),
                                        prefWidth(KNOB_SIZE),
                                        prefHeight(KNOB_SIZE),
                                        rounded(KNOB_RADIUS, leftKnobColor))
                                .children(() -> {
                                });
                        spacer();
                        card()
                                .name("setting-switch-knob-on")
                                .props(
                                        size(KNOB_SIZE),
                                        prefWidth(KNOB_SIZE),
                                        prefHeight(KNOB_SIZE),
                                        rounded(KNOB_RADIUS, rightKnobColor))
                                .children(() -> {
                                });
                    });
        });
    }
}
