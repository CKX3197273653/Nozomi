package org.mate.mate10.service.Impl;

import dev.langchain4j.model.ollama.OllamaChatModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * 不启动 Spring：直接 new 出真实的 langchain4j 模型实例（假 apiKey / 不发网络请求），
 * 验证「从 bean 自己问出模型名」这条路真的走得通。
 */
class AnalyzeModelTagProviderTest {

    private static final String FAKE_KEY = "sk-fake-for-test-only";

    @Test
    void 正例_cloud模型自报名字带provider前缀() {
        OpenAiChatModel model = OpenAiChatModel.builder()
                .baseUrl("https://api.deepseek.com")
                .apiKey(FAKE_KEY)
                .modelName("deepseek-chat")
                .build();

        assertEquals("open_ai:deepseek-chat", new AnalyzeModelTagProvider(model, "").tag(),
                "modelName 必须从 defaultRequestParameters() 取到，且带 provider 前缀");
    }

    @Test
    void 正例_ollama模型自报名字() {
        OllamaChatModel model = OllamaChatModel.builder()
                .baseUrl("http://localhost:11434")
                .modelName("deepseek-r1:latest")
                .build();

        assertEquals("ollama:deepseek-r1:latest", new AnalyzeModelTagProvider(model, "").tag(),
                "两个 profile 的模型名不同，指纹必须能区分");
    }

    @Test
    void 正例_人工覆盖优先于自动探测() {
        OpenAiChatModel model = OpenAiChatModel.builder()
                .baseUrl("https://api.deepseek.com")
                .apiKey(FAKE_KEY)
                .modelName("deepseek-chat")
                .build();

        assertEquals("my-gateway-v2", new AnalyzeModelTagProvider(model, " my-gateway-v2 ").tag(),
                "同名不同权重（换网关）时靠人工覆盖兜底；首尾空格要 trim 掉");
    }

    @Test
    void 反例_模型不报名字时退化为unknown而不是空串() {
        //builder 不设 modelName -> defaultRequestParameters().modelName() == null（已实测）
        OpenAiChatModel nameless = OpenAiChatModel.builder()
                .baseUrl("https://api.deepseek.com")
                .apiKey(FAKE_KEY)
                .build();

        String tag = new AnalyzeModelTagProvider(nameless, "").tag();
        assertEquals("unknown", tag, "取不到名字必须明确退化，不能返回 null/空串");
        assertNotEquals("", tag);   //空串会让「两个不同模型」算成同一口径
    }
}
