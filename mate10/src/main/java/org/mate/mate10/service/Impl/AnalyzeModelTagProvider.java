package org.mate.mate10.service.Impl;

import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequestParameters;
import lombok.extern.slf4j.Slf4j;
import org.mate.mate10.service.AnalyzeModelTagSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 从 {@code ChatModel} bean 自己问出模型名，不依赖任何配置文件。
 *
 * <p>为什么能从 bean 读：{@code ChatModel} 接口没有 {@code modelName()}，但有一个
 * default 方法 {@code defaultRequestParameters()}。接口的默认实现返回空壳
 * （{@code DefaultChatRequestParameters}，所有字段都是 null），而
 * {@code OpenAiChatModel} / {@code OllamaChatModel} 都<b>覆写</b>了它，返回自己
 * builder 里设的那份 —— 所以我们运行时拿到的是「实际生效值」，不是「配置原文」。
 * 配置类被改、模型名被硬编码，这个值都跟着变。</p>
 *
 * <p>为什么仍保留人工覆盖（{@code app.ai.analyze-model-tag}）：
 * {@code modelName} 只描述模型<b>叫什么</b>，不描述<b>权重是哪份</b>。
 * 把 baseUrl 从官方换到兼容网关、名字仍叫 {@code deepseek-chat} 时，
 * 指纹不会变 → 会误短路。这条路必须留一个人工兜底。</p>
 */
@Slf4j
@Component
public class AnalyzeModelTagProvider implements AnalyzeModelTagSource {

    private final ChatModel chatModel;
    private final String override;

    public AnalyzeModelTagProvider(ChatModel chatModel,
                                   @Value("${app.ai.analyze-model-tag:}") String override) {
        this.chatModel = chatModel;
        this.override = override == null ? "" : override.trim();
        if (!this.override.isEmpty()) {
            log.warn("[InputFp] modelTag 被配置覆盖 override={}（自动探测已跳过）", this.override);
        }
        //构造期探测一次：早发现早告警。不能放进 tag()，否则每算一次指纹刷一行日志
        log.info("[InputFp] modelTag = {}", tag());
    }

    @Override
    public String tag() {
        if (!override.isEmpty()) {
            return override;
        }
        ChatRequestParameters p = chatModel.defaultRequestParameters();
        String name = (p == null) ? null : p.modelName();
        if (name == null || name.isBlank()) {
            log.warn("[InputFp] 模型未自报名称 → modelTag=unknown；换模型后指纹不会自动失效，"
                    + "请显式配 app.ai.analyze-model-tag");
            return "unknown";
        }
        //provider 前缀多一层保险：同名模型跨 provider（open_ai / ollama）也算不同口径
        return chatModel.provider().name().toLowerCase() + ":" + name;
    }
}
