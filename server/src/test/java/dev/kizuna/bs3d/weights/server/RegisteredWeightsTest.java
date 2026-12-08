package dev.kizuna.bs3d.weights.server;

import com.google.gson.JsonParser;
import dev.kizuna.backpack3d.item.ItemMetadata;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.SavedInventory;
import dev.kizuna.backpack3d.server.InventoryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.Items;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class RegisteredWeightsTest {
    private static List<Item> invalidItems;

    @BeforeAll
    static void bootstrap() {
        // 不覆盖其他测试使用的原版条目，每个注册一次的物品代表一种配置。
        TestRegistries.bootstrap();
        invalidItems = List.of(Items.COAL, Items.CHARCOAL, Items.COPPER_INGOT, Items.IRON_NUGGET,
                Items.GOLD_NUGGET, Items.QUARTZ, Items.AMETHYST_SHARD);
        register(Items.GOLD_INGOT, "{\"grams\":375}");
        register(Items.NETHER_STAR, "{\"grams\":0}");
        register(Items.DIAMOND, "{\"grams\":1000000000}");
        var invalid = List.of("{}", "{\"grams\":-1}", "{\"grams\":1.5}", "{\"grams\":\"100\"}",
                "{\"grams\":1000000001}", "{\"grams\":9223372036854775808}", "{\"grams\":null}");
        for (int index = 0; index < invalidItems.size(); index++) {
            register(invalidItems.get(index), invalid.get(index));
        }
        ItemMetadata.register(Items.EMERALD, "", Map.of(
                Identifier.fromNamespaceAndPath("another_addon", "weight"),
                JsonParser.parseString("{\"grams\":999}").getAsJsonObject()));
    }

    @Test
    void registeredWeightWinsOverDataPackAndFeedsServerCalculation() {
        var rules = new WeightRules();
        rules.onResourceManagerReload(rule("minecraft:gold_ingot", "900"));
        var stack = new ItemStack(Items.GOLD_INGOT, 3);
        var inventory = new InventoryAccess.Snapshot(
                SavedInventory.getDefaultInstance(), List.of(stack), Map.of());
        var factors = BurdenFactors.parse(
                "hotbar = 1\nmain = 1\narmor = 1\noffhand = 1\ncursor = 1\nworn_containers = 1\naccessories = 1\n");
        var calculator = new WeightCalculator(rules::unitGrams, BurdenSlots.VANILLA, factors);
        var state = calculator.calculate(inventory, ItemStack.EMPTY, TestRegistries.VANILLA);
        assertEquals(1125, state.getTotalGrams());
    }

    @Test
    void zeroAndMaximumAreValidRegisteredWeights() {
        var rules = new WeightRules();
        assertEquals(0, rules.unitGrams(new ItemStack(Items.NETHER_STAR)));
        assertEquals(1_000_000_000L, rules.unitGrams(new ItemStack(Items.DIAMOND)));
    }

    @Test
    void invalidRegisteredFieldsWarnAndFallBack() {
        var rules = new WeightRules();
        rules.onResourceManagerReload(rule("minecraft:coal", "80"));
        try (var logs = new WeightLogs()) {
            for (var item : invalidItems) {
                long expected = item == Items.COAL ? 80 : WeightRules.DEFAULT_UNIT_GRAMS;
                assertEquals(expected, rules.unitGrams(new ItemStack(item)));
                assertEquals(expected, rules.unitGrams(new ItemStack(item)));
            }
            assertEquals(invalidItems.size(), logs.warnMessages.size());
            assertTrue(logs.warnMessages.stream().allMatch(message ->
                    message.contains("bs3d_weights:weight") && message.contains("无效")));
        }
    }

    @Test
    void missingFieldLogsDebugOnceUntilSuccessfulReload() {
        var rules = new WeightRules();
        try (var logs = new WeightLogs()) {
            // 同名但不同命名空间的附属字段不能冒充本附属重量，空栈不触发诊断。
            assertEquals(0, rules.unitGrams(ItemStack.EMPTY));
            assertTrue(logs.debugMessages.isEmpty());
            assertEquals(100, rules.unitGrams(new ItemStack(Items.EMERALD)));
            assertEquals(100, rules.unitGrams(new ItemStack(Items.EMERALD)));
            assertEquals(1, logs.debugMessages.size());
            assertTrue(logs.debugMessages.getFirst().contains("minecraft:emerald"));
            assertTrue(logs.debugMessages.getFirst().contains("bs3d_weights:weight"));
            assertTrue(logs.warnMessages.isEmpty());

            assertThrows(IllegalArgumentException.class,
                    () -> rules.onResourceManagerReload(rule("minecraft:emerald", "-1")));
            assertEquals(100, rules.unitGrams(new ItemStack(Items.EMERALD)));
            assertEquals(1, logs.debugMessages.size());
            assertTrue(logs.warnMessages.isEmpty());

            rules.onResourceManagerReload(rule("minecraft:emerald", "700"));
            assertEquals(700, rules.unitGrams(new ItemStack(Items.EMERALD)));
            assertEquals(700, rules.unitGrams(new ItemStack(Items.EMERALD)));
            assertEquals(2, logs.debugMessages.size());
            assertTrue(logs.warnMessages.isEmpty());
        }
    }

    @Test
    void stackNbtCannotOverrideServerRegistrationOrFallback() {
        var rules = new WeightRules();
        for (var item : List.of(Items.GOLD_INGOT, Items.EMERALD)) {
            var stack = new ItemStack(item);
            var forged = new CompoundTag();
            forged.putLong("grams", 0);
            CustomData.update(DataComponents.CUSTOM_DATA, stack, root -> {
                var optional = new CompoundTag();
                optional.put("bs3d_weights:weight", forged);
                root.put("optional", optional);
            });
            assertEquals(item == Items.GOLD_INGOT ? 375 : 100, rules.unitGrams(stack));
        }
    }

    private static void register(Item item, String json) {
        ItemMetadata.register(item, "", Map.of(WeightRules.WEIGHT_FIELD,
                JsonParser.parseString(json).getAsJsonObject()));
    }

    private static TestResources rule(String item, String grams) {
        var id = Identifier.fromNamespaceAndPath("test", "bs3d_weights/weights/registered.json");
        byte[] bytes = ("{\"item\":\"" + item + "\",\"grams\":" + grams + "}")
                .getBytes(StandardCharsets.UTF_8);
        return new TestResources(Map.of(id, new Resource(null, () -> new ByteArrayInputStream(bytes))));
    }

    private static final class WeightLogs extends AbstractAppender implements AutoCloseable {
        private final Logger logger = (Logger) LogManager.getLogger(WeightRules.class);
        private final Level previousLevel = logger.getLevel();
        private final List<String> debugMessages = new ArrayList<>();
        private final List<String> warnMessages = new ArrayList<>();

        WeightLogs() {
            super("registered-weight-logs", null, null, false, Property.EMPTY_ARRAY);
            // 只为重量规则的 logger 临时开启 DEBUG，避免依赖测试运行器的默认级别。
            start();
            logger.addAppender(this);
            logger.setLevel(Level.DEBUG);
        }

        @Override
        public void append(LogEvent event) {
            // 分开捕获真实的 DEBUG 和 WARN，以便同时断言去重和告警级别。
            if (event.getLevel() == Level.DEBUG) {
                debugMessages.add(event.getMessage().getFormattedMessage());
            } else if (event.getLevel() == Level.WARN) {
                warnMessages.add(event.getMessage().getFormattedMessage());
            }
        }

        @Override
        public void close() {
            // 恢复原来的日志级别，避免影响同一测试进程中的其他用例。
            logger.removeAppender(this);
            logger.setLevel(previousLevel);
            stop();
        }
    }
}
