package dev.kizuna.bs3d.weights.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.kizuna.backpack3d.client.ContainerDetails;
import dev.kizuna.bs3d.weights.client.WeightTiers.Level;
import dev.kizuna.bs3d.weights.client.WeightTiers.Tier;
import dev.kizuna.bs3d.weights.protocol.pb.WeightsProtocol.ContainerWeight;
import dev.kizuna.bs3d.weights.protocol.pb.WeightsProtocol.Status;
import dev.kizuna.bs3d.weights.protocol.pb.WeightsProtocol.WeightState;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WeightTiersTest {
    @BeforeEach
    @AfterEach
    void forgetSource() {
        WeightTiers.reset();
    }

    @Test
    void noRegisteredSourceMeansNoTiers() {
        assertTrue(WeightTiers.current().isEmpty());
    }

    @Test
    void registeredSourceIsReadEveryTimeSoLaterReadingsShowUp() {
        // 来源起先给不出（读数没到），之后给出三条线：界面下一帧就看得到，不用重新登记。
        var lines = new ArrayList<Tier>();
        WeightTiers.register(() -> lines);
        assertTrue(WeightTiers.current().isEmpty());
        lines.add(new Tier(0, Level.NORMAL));
        lines.add(new Tier(35_000, Level.HEAVY));
        lines.add(new Tier(224_000, Level.OVERLOADED));
        assertEquals(List.of(new Tier(0, Level.NORMAL), new Tier(35_000, Level.HEAVY),
                new Tier(224_000, Level.OVERLOADED)), WeightTiers.current());
    }

    @Test
    void secondSourceIsRefused() {
        WeightTiers.register(List::of);
        assertThrows(IllegalStateException.class, () -> WeightTiers.register(List::of));
    }

    @Test
    void tiersMustAscendWithoutRepeats() {
        assertThrows(IllegalArgumentException.class, () -> new Tier(-1, Level.NORMAL));
        assertThrows(IllegalArgumentException.class, () -> WeightTiers.ordered(
                List.of(new Tier(35_000, Level.HEAVY), new Tier(0, Level.NORMAL))));
        assertThrows(IllegalArgumentException.class, () -> WeightTiers.ordered(
                List.of(new Tier(35_000, Level.HEAVY), new Tier(35_000, Level.OVERLOADED))));
    }

    @Test
    void loadCarriesBothNumbersAndRegisteredTiers() {
        var view = new WeightView();
        // 还没同步：没有读数，界面不显示成 0。
        assertTrue(view.load(List.of()).isEmpty());
        view.accept(state(1, Status.OK, 7_450, 12_300));
        // 没有附属登记档位：两个数照给，档位为空，负重条不亮。
        var bare = view.load(List.of()).orElseThrow();
        assertEquals(7_450, bare.totalGrams());
        assertEquals(12_300, bare.effectiveGrams());
        assertTrue(bare.tiers().isEmpty());
        assertEquals(ContainerDetails.Level.NORMAL, bare.level());
        // 登记了档位：原样带出去，现在落在哪一档由有效负重决定。
        var tiers = List.of(new Tier(0, Level.NORMAL), new Tier(10_000, Level.HEAVY),
                new Tier(20_000, Level.OVERLOADED));
        var load = view.load(tiers).orElseThrow();
        assertEquals(List.of(new ContainerDetails.Tier(0, ContainerDetails.Level.NORMAL),
                new ContainerDetails.Tier(10_000, ContainerDetails.Level.HEAVY),
                new ContainerDetails.Tier(20_000, ContainerDetails.Level.OVERLOADED)), load.tiers());
        assertEquals(ContainerDetails.Level.HEAVY, load.level());
        // 服务端算不出：读数收回，不沿用上一份。
        view.accept(state(2, Status.INVALID_INVENTORY, 0, 0));
        assertTrue(view.load(tiers).isEmpty());
    }

    @Test
    void containerWeightIsTheTotalOfThatInstanceOnly() {
        var view = new WeightView();
        assertTrue(view.containerGrams("pouch").isEmpty());
        view.accept(state(1, Status.OK, 3_000, 3_000).toBuilder()
                .addContainers(ContainerWeight.newBuilder().setContainerId("pouch").setContentsGrams(600)
                        .setTotalGrams(900))
                .addContainers(ContainerWeight.newBuilder().setContainerId("basket").setContentsGrams(4_000)
                        .setTotalGrams(5_200))
                .build());
        assertEquals(900, view.containerGrams("pouch").orElseThrow());
        assertEquals(5_200, view.containerGrams("basket").orElseThrow());
        assertTrue(view.containerGrams("gone").isEmpty());
    }

    private static WeightState state(long revision, Status status, long total, long effective) {
        return WeightState.newBuilder()
                .setSession("a")
                .setRevision(revision)
                .setStatus(status)
                .setTotalGrams(total)
                .setEffectiveGrams(effective)
                .build();
    }
}
