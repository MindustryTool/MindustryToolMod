package mindustrytool.features.autoplay.tasks;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import arc.struct.Seq;
import mindustry.Vars;
import mindustry.core.ContentLoader;
import mindustry.world.Block;
import mindustry.world.blocks.production.GenericCrafter;
import mindustry.world.meta.BuildVisibility;
import mindustrytool.test.MindustryTestEnv;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class FactorySupplyTaskTest extends MindustryTestEnv {

    @BeforeEach
    void setUp() {
        Vars.content = new ContentLoader();
    }

    @Test
    void hiddenCraftersAreExcludedFromEligibleBlocksList() {
        GenericCrafter hiddenUpgrade = new GenericCrafter("hidden-upgrade");
        hiddenUpgrade.buildVisibility = BuildVisibility.hidden;
        hiddenUpgrade.id = (short) Vars.content.blocks().size;
        Vars.content.handleContent(hiddenUpgrade);

        GenericCrafter shownCrafter = new GenericCrafter("shown-crafter");
        shownCrafter.buildVisibility = BuildVisibility.shown;
        shownCrafter.id = (short) Vars.content.blocks().size;
        Vars.content.handleContent(shownCrafter);

        assertTrue(FactorySupplyTask.isEligibleBlock(hiddenUpgrade));

        Seq<Block> eligible = FactorySupplyTask.eligibleBlocks();
        assertFalse(eligible.contains(hiddenUpgrade));
        assertTrue(eligible.contains(shownCrafter));
    }
}
