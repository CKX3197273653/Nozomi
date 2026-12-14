package org.mate.mate10.service;

/**
 * 「当前用来分析的模型」的口径标识来源。
 *
 * <p>只定义一个方法，是为了把<b>认识 Spring 的那部分</b>和<b>算哈希的那部分</b>隔开：
 * 指纹算法只吃一个 String，测试里用 {@code () -> "test:model"} 就能喂，
 * 不需要造一个假的 {@code ChatModel}、也不需要 mockito。</p>
 *
 * <p>实现必须认准「分析真正在用的那个 bean」（{@code ChatModelFactory.getChatModel()}），
 * 不能拿 Agent 的模型来顶 —— 否则会出现「用一个模型算指纹、另一个模型做分析」。</p>
 */
public interface AnalyzeModelTagSource {

    /**
     * 永不返回 null。形如 {@code open_ai:deepseek-chat} / {@code ollama:deepseek-r1:latest}；
     * 探测失败时返回 {@code unknown} 并留下告警日志。
     */
    String tag();
}
