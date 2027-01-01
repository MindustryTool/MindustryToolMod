package solim.input;

import static org.junit.jupiter.api.Assertions.*;

import arc.Core;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import solim.modifier.Values;
import solim.reactive.Signal;
import solim.test.SolimEnv;

class SwitchComponentTest extends SolimEnv {

    @BeforeAll
    static void checkArcContext() {
        Assumptions.assumeTrue(Core.scene != null, "Arc Core.scene is null; skipping skin-dependent tests");
    }

    @Test
    void signalUpdatesCheckedState() {
        Signal<Boolean> on = Signal.of(false);
        Switch sw = new Switch(on);

        assertFalse(sw.isChecked());

        on.set(true);
        assertTrue(sw.isChecked());

        on.set(false);
        assertFalse(sw.isChecked());
        sw.dispose();
    }

    @Test
    void staticFactoryCreatesLabeledSwitch() {
        Switch sw = Switch.of("Enable", Signal.of(true));
        assertTrue(sw.isChecked());
        assertNotNull(sw.label());
        assertEquals("Enable", sw.label().getText().toString());
        sw.dispose();
    }

    @Test
    void nameModifierUpdatesElementName() {
        Switch sw = new Switch(Signal.of(false)).name("sw");
        assertEquals("sw", sw.element().name);
        sw.dispose();
    }

    @Test
    void elementIsSameAsButton() {
        Switch sw = new Switch(Signal.of(false));
        assertSame(sw.button(), sw.element());
        sw.dispose();
    }

    @Test
    void acceptsWrapPropWithoutThrowing() {
        Switch sw = Switch.of("Long label", Signal.of(false));
        assertEquals(0f, sw.label().getPrefWidth());

        sw.props(Values.wrap(false));
        assertTrue(sw.label().getPrefWidth() > 0f);

        sw.props(Values.wrap(true));
        assertEquals(0f, sw.label().getPrefWidth());
        sw.dispose();
    }
}
