package dev.kizuna.bs3d.weights.client;

import dev.kizuna.backpack3d.client.ContainerDetails;
import dev.kizuna.bs3d.weights.protocol.pb.WeightsProtocol.Status;
import dev.kizuna.bs3d.weights.protocol.pb.WeightsProtocol.WeightState;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;

/** 只缓存和格式化服务端结果；不依赖客户端物品、NBT 或重量规则。 */
public final class WeightView {
    // 克转换为千克时，十进制小数点左移三位。
    private static final int KILOGRAM_DECIMAL_SCALE = 3;
    private WeightState state = WeightState.getDefaultInstance();

    public void accept(WeightState next) {
        // 同连接旧修订直接忽略；新连接状态由 Framework 的连接代次过滤。
        if (next.getSession().equals(state.getSession()) && next.getRevision() <= state.getRevision()) {
            return;
        }
        if (next.getSession().isBlank() || next.getRevision() <= 0) {
            throw new IllegalArgumentException("重量快照连接身份或修订号无效");
        }
        if (next.getStatus() == Status.UNRECOGNIZED || next.getStatus() == Status.STATUS_UNSPECIFIED) {
            throw new IllegalArgumentException("重量快照缺少有效状态");
        }
        if (next.getTotalGrams() < 0 || next.getEffectiveGrams() < 0) {
            throw new IllegalArgumentException("随身实重和有效负重不能为负数");
        }
        // 完整校验明细后才替换缓存；重复身份或错误数值不会覆盖最后有效结果。
        Set<String> identities = new HashSet<>();
        for (var container : next.getContainersList()) {
            if (container.getContainerId().isBlank() || !identities.add(container.getContainerId())) {
                throw new IllegalArgumentException("容器实例身份为空或重复");
            }
            if (container.getContentsGrams() < 0 || container.getTotalGrams() < container.getContentsGrams()) {
                throw new IllegalArgumentException("容器重量不能为负数，总重不能小于内容重量");
            }
        }
        state = next;
    }

    public WeightState state() {
        return state;
    }

    public void clear() {
        state = WeightState.getDefaultInstance();
    }

    /**
     * 给界面自己排版用的数值读数：实重、负重和档位线。还没同步或服务端算不出时为空，界面不把未知显示成零。
     *
     * @param tiers 做负重惩罚的附属登记的档位线；没有登记时传空表
     */
    public Optional<ContainerDetails.Load> load(List<WeightTiers.Tier> tiers) {
        if (state.getStatus() != Status.OK) {
            return Optional.empty();
        }
        var lines = new ArrayList<ContainerDetails.Tier>();
        for (var tier : tiers) {
            lines.add(new ContainerDetails.Tier(tier.fromGrams(), level(tier.level())));
        }
        return Optional.of(new ContainerDetails.Load(state.getTotalGrams(), state.getEffectiveGrams(), lines));
    }

    private static ContainerDetails.Level level(WeightTiers.Level level) {
        return switch (level) {
            case NORMAL -> ContainerDetails.Level.NORMAL;
            case HEAVY -> ContainerDetails.Level.HEAVY;
            case OVERLOADED -> ContainerDetails.Level.OVERLOADED;
        };
    }

    /** 指定容器实例的总重（自重加内容），克；快照里没有这件容器或重量不可用时为空。 */
    public OptionalLong containerGrams(String id) {
        if (state.getStatus() == Status.OK) {
            for (var container : state.getContainersList()) {
                if (container.getContainerId().equals(id)) {
                    return OptionalLong.of(container.getTotalGrams());
                }
            }
        }
        return OptionalLong.empty();
    }

    public static String kilograms(long grams) {
        // 用十进制移动三位保留克精度，不能经浮点换算把大重量或一克差异舍掉。
        return BigDecimal.valueOf(grams, KILOGRAM_DECIMAL_SCALE)
                .stripTrailingZeros()
                .toPlainString() + " kg";
    }
}
