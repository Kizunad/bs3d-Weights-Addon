package dev.kizuna.bs3d.weights.server;

import static org.junit.jupiter.api.Assertions.*;

import dev.kizuna.backpack3d.item.AccessoryItems;
import dev.kizuna.backpack3d.item.ItemRegistrations;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.Volumes;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.SavedInventory;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornAccessory;
import dev.kizuna.backpack3d.server.InventoryAccess;
import dev.kizuna.backpack3d.service.TransferService;
import java.util.List;
import java.util.Map;
import net.minecraft.core.component.DataComponentInitializers;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** 挂件自身和格内物品都计入实重；身上的挂件走 accessories 系数，放在背包里照原版槽的来源。 */
class AccessoryWeightTest {
    private static final Identifier POUCH = Identifier.parse("weights_test:food_pouch");
    private static final long POUCH_GRAMS = 240;
    private static final long BREAD_GRAMS = 90;
    private static final int BREAD = 3;

    @BeforeAll
    static void bootstrap() {
        TestRegistries.bootstrap();
        ItemRegistrations.registerText("weights-accessory", """
                version: 1
                items { id: "weights_test:food_pouch" accessory {
                  title: "食物囊" model: "weights_test:food_pouch"
                  binding { layer: "acc_left_hip" bone: "pelvis" }
                  slots { filter { component: "minecraft:food" } }
                  slots { filter { component: "minecraft:food" } }
                  color: "#6FBF5A" icon: "weights_test:icon" draw_ticks: 6
                  draw_animation: "weights_test:draw" draw_muscles: "left_arm"
                } }
                """);
        BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(TestRegistries.VANILLA)
                .forEach(DataComponentInitializers.PendingComponents::apply);
    }

    @Test
    void wornAccessoryCountsItselfAndItsSlotsUnderAccessoriesFactor() {
        ItemStack pouch = pouch();
        var calculator = calculator("hotbar = 0\nmain = 2\narmor = 1\noffhand = 1\ncursor = 1\n"
                + "worn_containers = 1\naccessories = 0.5\n");
        var state = calculator.calculate(snapshot(List.of(), worn(pouch)), ItemStack.EMPTY, TestRegistries.VANILLA);
        long total = POUCH_GRAMS + BREAD * BREAD_GRAMS;
        assertEquals(total, state.getTotalGrams());
        assertEquals(total / 2, state.getEffectiveGrams());
    }

    @Test
    void accessoryInHotbarKeepsSameRealWeightAndDuplicateIsRejected() {
        ItemStack pouch = pouch();
        var calculator = calculator("hotbar = 0\nmain = 2\narmor = 1\noffhand = 1\ncursor = 1\n"
                + "worn_containers = 1\naccessories = 1\n");
        var hotbar = calculator.calculate(snapshot(List.of(pouch), TransferService.empty()),
                ItemStack.EMPTY, TestRegistries.VANILLA);
        assertEquals(POUCH_GRAMS + BREAD * BREAD_GRAMS, hotbar.getTotalGrams());
        assertEquals(0, hotbar.getEffectiveGrams());
        assertThrows(IllegalArgumentException.class, () -> calculator.calculate(
                snapshot(List.of(pouch.copy()), worn(pouch)), ItemStack.EMPTY, TestRegistries.VANILLA));
    }

    private static ItemStack pouch() {
        ItemStack pouch = AccessoryItems.create(POUCH);
        AccessoryItems.setContents(pouch, List.of(new ItemStack(Items.BREAD, BREAD), ItemStack.EMPTY),
                TestRegistries.VANILLA);
        return pouch;
    }

    private static WeightCalculator calculator(String factors) {
        return new WeightCalculator(AccessoryWeightTest::unitGrams, BurdenSlots.VANILLA, BurdenFactors.parse(factors));
    }

    private static long unitGrams(ItemStack stack) {
        if (AccessoryItems.definition(stack) != null) {
            return POUCH_GRAMS;
        }
        return BREAD_GRAMS;
    }

    private static SavedInventory worn(ItemStack stack) {
        var worn = WornAccessory.newBuilder()
                .setId(AccessoryItems.identity(stack))
                .setStackNbt(StackCodec.encode(stack, TestRegistries.VANILLA))
                .setLayer("acc_left_hip")
                .setBaseSize(Volumes.UNIT)
                .build();
        return TransferService.empty().toBuilder().addWornAccessories(worn).build();
    }

    private static InventoryAccess.Snapshot snapshot(List<ItemStack> slots, SavedInventory worn) {
        return new InventoryAccess.Snapshot(worn, slots, Map.of());
    }
}
