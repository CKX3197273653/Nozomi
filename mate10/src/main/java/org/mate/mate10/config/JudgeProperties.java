package org.mate.mate10.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "judge")
public class JudgeProperties {
    private boolean enabled = false;          // 默认关：漏配的一切环境都能起来
    private String baseUrl;
    private String apiKey;
    private String model;
    private Double temperature = 0.0;         // 判卷要可复现
    private Integer maxTokens = 2000;
    private Integer timeoutSeconds = 60;
    private Integer maxRetries = 1;
}