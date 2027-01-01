package solim.input;

import arc.Core;
import arc.func.Cons;
import arc.graphics.Color;
import arc.scene.ui.Button;
import arc.scene.ui.Button.ButtonStyle;
import arc.scene.ui.Label;
import arc.scene.ui.Label.LabelStyle;
import arc.scene.ui.layout.Cell;
import arc.scene.ui.layout.Table;
import arc.util.Nullable;
import solim.core.Component;
import solim.core.DisposableAction;
import solim.core.OwnershipContext;
import solim.core.SolimToken;
import solim.core.Units;
import solim.graphics.RoundedDrawable;
import solim.modifier.CheckableCapability;
import solim.modifier.Configurable;
import solim.modifier.PendingCellConfig;
import solim.modifier.Props;
import solim.modifier.WrappableCapability;
import solim.reactive.Effect;
import solim.reactive.Readable;
import solim.reactive.Signal;
import solim.reactive.TwoWayBinding;

public final class Switch extends Component
        implements Configurable<Switch>, CheckableCapability, WrappableCapability {

    private static final float TRACK_WIDTH = Units.unit(11f);
    private static final float TRACK_HEIGHT = Units.unit(6f);
    private static final float TRACK_PADDING = Units.unit(0.75f);
    private static final float KNOB_SIZE = Units.unit(4.5f);
    private static final int PILL_RADIUS = Units.unit(3) - 1;
    private static final int KNOB_RADIUS = Units.unit(2);

    private static final Color DEFAULT_ACTIVE_TRACK = new Color(0.420f, 0.310f, 0.890f, 1.0f);
    private static final Color DEFAULT_ACTIVE_BORDER = new Color(0.490f, 0.390f, 0.960f, 1.0f);
    private static final Color DEFAULT_INACTIVE_TRACK = new Color(0.145f, 0.145f, 0.165f, 1.0f);
    private static final Color DEFAULT_INACTIVE_BORDER = new Color(1.0f, 1.0f, 1.0f, 0.15f);
    private static final Color DEFAULT_ACTIVE_KNOB = Color.white.cpy();
    private static final Color DEFAULT_INACTIVE_KNOB = new Color(0.630f, 0.630f, 0.660f, 1.0f);
    private static final Color DEFAULT_LABEL_COLOR = new Color(0.630f, 0.630f, 0.660f, 1.0f);

    private final Button button;
    private final @Nullable Label labelWidget;
    private final @Nullable Cell<Label> labelCell;
    private final Table track;
    private final RoundedDrawable trackDrawable;
    private final RoundedDrawable leftKnobDrawable;
    private final RoundedDrawable rightKnobDrawable;
    private final PendingCellConfig constraints = new PendingCellConfig();

    private Color activeTrackColor = DEFAULT_ACTIVE_TRACK.cpy();
    private Color activeBorderColor = DEFAULT_ACTIVE_BORDER.cpy();
    private Color inactiveTrackColor = DEFAULT_INACTIVE_TRACK.cpy();
    private Color inactiveBorderColor = DEFAULT_INACTIVE_BORDER.cpy();
    private Color activeKnobColor = DEFAULT_ACTIVE_KNOB.cpy();
    private Color inactiveKnobColor = DEFAULT_INACTIVE_KNOB.cpy();

    private @Nullable Props<Switch> pending;
    private boolean state;
    private boolean updatingFromModel;

    public Switch(Signal<Boolean> signal) {
        this("", signal);
    }

    public Switch(String label, Signal<Boolean> signal) {
        this(label, Boolean.TRUE.equals(signal.peek()));
        OwnershipContext.push(this);
        try {
            new TwoWayBinding<>(
                    signal,
                    () -> state,
                    val -> applyModelState(Boolean.TRUE.equals(val)),
                    onChange -> {
                        button.changed(() -> {
                            if (updatingFromModel) {
                                return;
                            }
                            state = !state;
                            applyVisualState(state);
                            onChange.run();
                        });
                        return DisposableAction.empty();
                    });
        } finally {
            OwnershipContext.pop();
        }
    }

    public Switch(String label, boolean initial, @Nullable Cons<Boolean> onChanged) {
        this(label, initial);
        if (onChanged != null) {
            button.changed(() -> {
                if (updatingFromModel) {
                    return;
                }
                state = !state;
                applyVisualState(state);
                onChanged.get(state);
            });
        }
    }

    public Switch(Readable<Boolean> checked, Runnable onToggle) {
        this("", checked, onToggle);
    }

    public Switch(String label, Readable<Boolean> checked, Runnable onToggle) {
        this(label, Boolean.TRUE.equals(checked.peek()));
        button.changed(() -> {
            if (updatingFromModel) {
                return;
            }
            onToggle.run();
        });
        OwnershipContext.push(this);
        try {
            Effect.of(() -> applyModelState(Boolean.TRUE.equals(checked.get())));
        } finally {
            OwnershipContext.pop();
        }
    }

    private Switch(@Nullable String label, boolean initial) {
        super(new Button(new ButtonStyle()));
        this.button = (Button) element();
        SolimToken.bind(this.button, this, constraints);
        this.button.name = "solim-switch-switchBox";
        this.button.margin(0f);
        this.button.center().left();

        this.trackDrawable = RoundedDrawable.of(PILL_RADIUS, DEFAULT_INACTIVE_TRACK, 1f, DEFAULT_INACTIVE_BORDER);
        this.leftKnobDrawable = RoundedDrawable.of(KNOB_RADIUS, DEFAULT_INACTIVE_KNOB);
        this.rightKnobDrawable = RoundedDrawable.of(KNOB_RADIUS, Color.clear);

        this.track = new Table();
        this.track.name = "solim-switch-track";
        this.track.setBackground(trackDrawable);
        this.track.margin(TRACK_PADDING);
        this.track.center();

        Table leftKnob = new Table();
        leftKnob.name = "solim-switch-knob-off";
        leftKnob.setBackground(leftKnobDrawable);
        Table rightKnob = new Table();
        rightKnob.name = "solim-switch-knob-on";
        rightKnob.setBackground(rightKnobDrawable);

        this.track.add(leftKnob).size(KNOB_SIZE);
        this.track.add().growX();
        this.track.add(rightKnob).size(KNOB_SIZE);

        String resolvedLabel = label != null ? label : "";
        if (!resolvedLabel.isEmpty()) {
            this.labelWidget = Core.scene != null ? new Label(resolvedLabel) : new Label(resolvedLabel, new LabelStyle());
            this.labelWidget.setColor(DEFAULT_LABEL_COLOR);
            this.labelWidget.setWrap(true);
            this.labelCell = this.button.add(this.labelWidget).growX().minWidth(0f).left().padRight(Units.unit(2f));
        } else {
            this.labelWidget = null;
            this.labelCell = null;
        }
        this.button.add(this.track).size(TRACK_WIDTH, TRACK_HEIGHT).minWidth(TRACK_WIDTH).center();

        applyModelState(initial);
    }

    public static Switch of(Signal<Boolean> signal) {
        return new Switch(signal);
    }

    public static Switch of(String label, Signal<Boolean> signal) {
        return new Switch(label, signal);
    }

    public static Switch of(String label, boolean initial, @Nullable Cons<Boolean> onChanged) {
        return new Switch(label, initial, onChanged);
    }

    public static Switch of(Readable<Boolean> checked, Runnable onToggle) {
        return new Switch(checked, onToggle);
    }

    public static Switch of(String label, Readable<Boolean> checked, Runnable onToggle) {
        return new Switch(label, checked, onToggle);
    }

    public Switch colors(
            Color activeTrack,
            Color activeBorder,
            Color inactiveTrack,
            Color inactiveBorder,
            Color activeKnob,
            Color inactiveKnob) {
        this.activeTrackColor = activeTrack.cpy();
        this.activeBorderColor = activeBorder.cpy();
        this.inactiveTrackColor = inactiveTrack.cpy();
        this.inactiveBorderColor = inactiveBorder.cpy();
        this.activeKnobColor = activeKnob.cpy();
        this.inactiveKnobColor = inactiveKnob.cpy();
        applyVisualState(state);
        return this;
    }

    public Button button() {
        return button;
    }

    public Table track() {
        return track;
    }

    public @Nullable Label label() {
        return labelWidget;
    }

    public Switch name(String name) {
        setName(name);
        return this;
    }

    public void setChecked(boolean checked) {
        applyModelState(checked);
    }

    public boolean isChecked() {
        return state;
    }

    public void setWrap(boolean wrap) {
        if (labelWidget != null) {
            labelWidget.setWrap(wrap);
        }
        if (labelCell != null && wrap) {
            labelCell.growX().minWidth(0f);
        }
    }

    @Override
    public PendingCellConfig cellConfig() {
        return constraints;
    }

    @Override
    public @Nullable Props<Switch> pendingProps() {
        return pending;
    }

    @Override
    public void setPendingProps(@Nullable Props<Switch> props) {
        this.pending = props;
    }

    @Override
    public Switch self() {
        return this;
    }

    private void applyModelState(boolean checked) {
        updatingFromModel = true;
        try {
            state = checked;
            button.setChecked(checked);
            applyVisualState(checked);
        } finally {
            updatingFromModel = false;
        }
    }

    private void applyVisualState(boolean checked) {
        trackDrawable.fillColor(checked ? activeTrackColor : inactiveTrackColor);
        trackDrawable.getBorderColor().set(checked ? activeBorderColor : inactiveBorderColor);
        leftKnobDrawable.fillColor(checked ? Color.clear : inactiveKnobColor);
        rightKnobDrawable.fillColor(checked ? activeKnobColor : Color.clear);
    }
}
