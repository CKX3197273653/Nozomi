package org.mate.mate10.common.qc;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mate.mate10.entity.qc.QcDefect;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * QcSeverityUtil 只是「QcSeverityRules → 中文标签」的兼容壳（20 行）。
 *
 * <p>所以这里【只测壳的职责】：委托是否生效、label 是否一字不差、scrap 有没有被吞。
 * 业务规则（9 条规则的优先级、成对阈值、顺序敏感性、真实样本）全部由
 * {@link QcSeverityRulesTest} 负责 —— 那边才有最小见证和 k-1/k/k+1。</p>
 *
 * <p>为什么重写：这套用例原本按【旧四级】写（HIGH→一般、LOW×2→合格），
 * 五级体系（368ce21）上线后一直红着；而同期 QcSeverityRulesTest 已经是正确的五级期望。
 * 同一批规则断言存在两份，改的时候必然漏一份 —— 只留一份才不会再错位。</p>
 */
class QcSeverityUtilTest {

    private static QcDefect d(String severity) {
        QcDefect defect = new QcDefect();
        defect.setSeverity(severity);
        return defect;
    }

    @Test
    @DisplayName("壳的职责：委托给 QcSeverityRules，结果与 judge() 的 label 完全一致")
    void from_delegatesToRules() {
        List<QcDefect> high = List.of(d("HIGH"));
        // 五级语义下 HIGH = 严重（旧四级里是「一般」—— 这正是修复前红掉的那条）
        assertThat(QcSeverityUtil.from(high))
                .isEqualTo(QcSeverityRules.judge(high, false).severity().label())
                .isEqualTo("严重");

        List<QcDefect> critical = List.of(d("CRITICAL"));
        assertThat(QcSeverityUtil.from(critical))
                .isEqualTo(QcSeverityRules.judge(critical, false).severity().label())
                .isEqualTo("致命");
    }

    @Test
    @DisplayName("label 映射：五个标签一字不差（规则测试只断言枚举值，抓不到 label 拼错）")
    void labelsAreExact() {
        assertThat(QcSeverity.QUALIFIED.label()).isEqualTo("合格");
        assertThat(QcSeverity.MINOR.label()).isEqualTo("轻微");
        assertThat(QcSeverity.GENERAL.label()).isEqualTo("一般");
        assertThat(QcSeverity.SEVERE.label()).isEqualTo("严重");
        assertThat(QcSeverity.FATAL.label()).isEqualTo("致命");
    }

    @Test
    @DisplayName("scrap 要透传：单参重载不能被悄悄当成 false")
    void scrapIsPropagated() {
        // 无缺陷但已报废 → 致命。这是唯一无法从缺陷列表算出来的分支，只能靠参数传进来
        assertThat(QcSeverityUtil.from(List.of(), true)).isEqualTo("致命");
        // 对照：同一份空列表，默认 false → 合格。没有这条，上面那条可能只是碰巧命中 NONE
        assertThat(QcSeverityUtil.from(List.of())).isEqualTo("合格");
    }

    @Test
    @DisplayName("空输入不炸：null / 空列表 → 合格")
    void emptyInputNeverThrows() {
        assertThat(QcSeverityUtil.from(null)).isEqualTo("合格");
        assertThat(QcSeverityUtil.from(List.of())).isEqualTo("合格");
    }
}