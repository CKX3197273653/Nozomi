package org.mate.mate10.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "app.chat")
public class ChatProperties {
    //历史消息条数上限
    private int maxHistoryMessages = 10;
    //历史消息字符预算
    private int maxHistoryChars = 2000;
    //系统提示词路径（正文在独立文件，yml 只留 classpath:/file: 路径；生产可用 CHAT_PROMPT_PATH 覆盖）
    private Resource systemPrompt;
    //会话（按 chatId）取几条
    private int agentSessionLimit = 4;
    //Agent 历史参考块的字符预算
    private int agentHistoryChars = 3000;
}