package org.mate.mate10.dto.rag;

/**
 * 一条检索命中：正文 + 来源文件。
 *
 * <p>为什么不直接用 TextSegment：关键词检索（Lucene）回来的是纯字符串，不是 TextSegment。
 * 用一个轻量 record，让两条召回路线（向量 / 关键词）能在同一层合并、去重、重排。</p>
 */
public record RetrievalHit(String text, String source) {

    public static RetrievalHit of(String text, String source) {
        // 空串统一收敛成 null：后面只判断 hasSource() 一处，避免 "" 和 null 两种"没有"
        return new RetrievalHit(text, (source == null || source.isBlank()) ? null : source);
    }

    public boolean hasSource() {
        return source != null;
    }
}