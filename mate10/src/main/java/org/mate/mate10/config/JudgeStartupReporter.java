package org.mate.mate10.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.mate.mate10.service.JudgeService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class JudgeStartupReporter implements ApplicationRunner {

    private final ObjectProvider<JudgeService> judge;   // 开关关着时取到 null，不会启动失败

    @Override
    public void run(ApplicationArguments args) {
        boolean on = judge.getIfAvailable() != null;
        log.info("[Judge] 裁判状态={}", on ? "已启用" : "未启用");
                System.getProperty("judge.enabled");
    }
}