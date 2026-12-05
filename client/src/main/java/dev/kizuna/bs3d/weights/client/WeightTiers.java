package dev.kizuna.bs3d.weights.client;

import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * 负重档位的登记处。Weights 只计重，不定多重算重；做负重惩罚的附属在客户端初始化时把自己的档位线登记到这里，
 * 背包页的负重条照着画。没有附属登记时负重条不亮，只显示实重和负重两个数。
 */
public final class WeightTiers {
    private static Supplier<List<Tier>> source;

    private WeightTiers() {}

    /** 一档的轻重程度，界面按它选颜色。 */
    public enum Level {
        NORMAL,
        HEAVY,
        OVERLOADED
    }

    /**
     * 一条档位线：有效负重达到 fromGrams 起算这一档。
     *
     * @param fromGrams 起算的有效负重，克，不小于 0
     */
    public record Tier(long fromGrams, Level level) {
        public Tier {
            Objects.requireNonNull(level);
            if (fromGrams < 0) {
                throw new IllegalArgumentException("档位的起算负重不能为负数：" + fromGrams);
            }
        }
    }

    /**
     * 登记档位线的来源。界面每帧来取，来源自己保证便宜；现在给不出（读数还没到）就返回空表。
     * 给出的表必须按起算克数从小到大、不重复，最后一档的起点就是负重条的满格。
     * 整个客户端只能有一个来源：两个附属各定一套档位时在初始化阶段直接失败。
     */
    public static void register(Supplier<List<Tier>> tiers) {
        Objects.requireNonNull(tiers);
        if (source != null) {
            throw new IllegalStateException("负重档位已经有附属登记，不能再登记一套");
        }
        source = tiers;
    }

    /** 现在的档位线；没有附属登记，或它现在给不出时为空表。 */
    static List<Tier> current() {
        return source == null ? List.of() : ordered(source.get());
    }

    static List<Tier> ordered(List<Tier> tiers) {
        long last = -1;
        for (Tier tier : tiers) {
            if (tier.fromGrams() <= last) {
                throw new IllegalArgumentException("负重档位必须按起算克数从小到大，且不能重复：" + tiers);
            }
            last = tier.fromGrams();
        }
        return List.copyOf(tiers);
    }

    /** 只给单测用：清掉登记，让每条用例从没有来源开始。 */
    static void reset() {
        source = null;
    }
}
