package org.mate.mate10.service.Impl;

import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import lombok.extern.slf4j.Slf4j;
import org.mate.mate10.config.JudgeProperties;
import org.mate.mate10.service.JudgeService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.time.Duration;

@Slf4j
@Service
@ConditionalOnProperty(prefix = "judge", name = "enabled", havingValue = "true")
public class JudgeServiceImpl implements JudgeService {

    private final ChatModel judge;

    public JudgeServiceImpl(JudgeProperties p) {
        // 开关开了却没 key —— 直接说清该配哪个环境变量，别让 langchain4j 抛它的内部消息
        if (p.getApiKey() == null || p.getApiKey().isBlank()) {
            throw new IllegalStateException(
                    "judge.enabled=true 但 MODELSCOPE_API_KEY 为空，请设置该环境变量或令 JUDGE_ENABLED=false");
        }
        this.judge = OpenAiChatModel.builder()
                .baseUrl(p.getBaseUrl())
                .apiKey(p.getApiKey())
                .modelName(p.getModel())
                .temperature(p.getTemperature())      // 0.0：判卷要可复现，别让它发挥
                .maxTokens(p.getMaxTokens())
                .timeout(Duration.ofSeconds(p.getTimeoutSeconds()))
                .maxRetries(p.getMaxRetries())
                .logRequests(false)                   // 准则原文+答案会进日志，别开
                .logResponses(false)
                .build();
        log.info("[Judge] 裁判模型就绪 model={}", p.getModel());
    }

    //出口,负责发出,拿原文,   JSON 解析交给调用方
    @Override
    public String judge(String prompt) {
        return judge.chat(prompt);
    }
}