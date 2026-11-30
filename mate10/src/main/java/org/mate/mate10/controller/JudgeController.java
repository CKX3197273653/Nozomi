package org.mate.mate10.controller;

import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.mate.mate10.common.BizException;
import org.mate.mate10.common.Result;
import org.mate.mate10.common.ResultCode;
import org.mate.mate10.service.JudgeService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Slf4j
@RestController
@RequestMapping("/rag/judge")
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "judge", name = "enabled", havingValue = "true")
public class JudgeController {
    private final JudgeService judgeService;

    @Data
    public static class PingReq {
        private String prompt;
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/ping")
    public Result<String> ping(@RequestBody PingReq req) {
        if (req == null || req.getPrompt() == null || req.getPrompt().isBlank()) {
            throw new BizException(ResultCode.BAD_REQUEST, "prompt 不能为空");
        }
        long t0 = System.currentTimeMillis();
        String out = judgeService.judge(req.getPrompt());
        log.info("[Judge] ping 完成 耗时={}ms 输出长度={}",
                System.currentTimeMillis() - t0, out == null ? 0 : out.length());
        return Result.success(out);
    }
}
