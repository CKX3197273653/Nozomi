package org.mate.mate10.common.qc;

import org.mate.mate10.entity.qc.QcDefect;

import java.util.List;
import java.util.function.Predicate;

public final class QcSeverityRules {
    //判定输入: 各等级缺陷数量 -> 事实标记(零件是否不可用/报废)
    public record Damage(int fatal, int severe, int general, int minor, boolean scrap) {
    }

    //判定输出: 等级 + 命中规则码 (规则码需要落库,审计才能回答为什么致命
    public record Verdict(QcSeverity severity, String code) {
    }

    public record Rule(String code, Predicate<Damage> when, QcSeverity result) {
    }

    //顺序即优先级: 从上到下 第一条命中的规则就是结论
    private static final List<Rule> RULES = List.of(
            new Rule("SCRAP",       d -> d.scrap(),         QcSeverity.FATAL),
            new Rule("HAS_FATAL",   d -> d.fatal() >= 1,    QcSeverity.FATAL),
            new Rule("SEVERE_GE_2", d -> d.severe() >= 2,   QcSeverity.FATAL),
            new Rule("SEVERE_1",    d -> d.severe() == 1,   QcSeverity.SEVERE),
            new Rule("GENERAL_GE_2",d -> d.general() >= 2,  QcSeverity.SEVERE),
            new Rule("GENERAL_1",   d -> d.general() == 1,  QcSeverity.GENERAL),
            new Rule("MINOR_GE_3",  d -> d.minor() >= 3,    QcSeverity.GENERAL),
            new Rule("MINOR_2",     d -> d.minor() == 2,    QcSeverity.MINOR),
            //1 条轻微刻意判合格(业务容忍)。显式写出来,规则码才能回答"为什么合格";
            //也因为不写它 minor==1 会悄悄掉进 NONE 兜底,看起来像"零缺陷"
            new Rule("TOLERATE_MINOR_1", d -> d.minor() == 1, QcSeverity.QUALIFIED),
            new Rule("NONE",        d -> true,              QcSeverity.QUALIFIED)
    );
    private QcSeverityRules() {
    }
    public static Verdict judge(Damage damage) {
        for (Rule rule : RULES) {
            if (rule.when().test(damage)) {
                return new Verdict(rule.result(), rule.code());
            }
        }
        // 第 9 条恒真，走到这里说明规则表被改坏了 —— 宁可炸，也别默默返回一个假结论
        throw new IllegalStateException("规则表不完整：最后一条应恒真");
    }
    /** 扫全部缺陷做计数 —— 绝不"看到第一条就下结论" */

    public static Damage count(List<QcDefect> defects, boolean scrap) {
        int fatal = 0, severe = 0, general = 0, minor = 0;
        if (defects != null) {
            for (QcDefect defect : defects) {
                QcSeverity s = QcSeverity.parse(defect == null ? null : defect.getSeverity());
                if (s == null) {
                    continue;   // 认不出的等级不猜，原始值还在库里可查
                }
                switch (s) {
                    case FATAL -> fatal++;
                    case SEVERE -> severe++;
                    case GENERAL -> general++;
                    case MINOR -> minor++;
                    default -> { }   // QUALIFIED 不是缺陷，不计入
                }
            }
        }
        return new Damage(fatal, severe, general, minor, scrap);
    }

    //判定由 缺陷列表+报废事实得出
    public static Verdict judge(List<QcDefect> defects, boolean scrap) {
        return judge(count(defects, scrap));
    }

}
