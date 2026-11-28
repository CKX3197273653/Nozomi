package org.mate.mate10.dto.rag;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 一个来源文件的命中统计：文件名 + 命中段数。
 *
 * <p>为什么单独一个 record：这个"怎么算一份文件命中几段"的规则有两处要用
 * （上下文注入的【依据】汇总行、前端标签），写在两处必然有一天不一致。</p>
 */
public record SourceStat(String source, int chunks) {

    /**
     * 按来源聚合。
     *
     * <p>排序是「段数多的在前，同段数按文件名」—— 不是随便排：两段输出必须稳定，
     * 否则同一个问题两次问出来的标签顺序不同，就没法拿它当判据对账。</p>
     */
    public static List<SourceStat> of(List<RetrievalHit> hits) {
        Map<String, Integer> count = new LinkedHashMap<>();
        if (hits != null) {
            for (RetrievalHit h : hits) {
                // 没有来源的块不参与统计：把它算成一个"未标注"文件，会让"依据 17 份"变假
                if (h.hasSource()) {
                    count.merge(h.source(), 1, Integer::sum);
                }
            }
        }
        List<SourceStat> stats = new ArrayList<>();
        count.forEach((source, chunks) -> stats.add(new SourceStat(source, chunks)));
        stats.sort((a, b) -> a.chunks() != b.chunks()
                ? Integer.compare(b.chunks(), a.chunks())
                : a.source().compareTo(b.source()));
        return stats;
    }
}