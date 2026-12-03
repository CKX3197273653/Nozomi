package org.mate.mate10.service.Impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.mate.mate10.dto.eval.CaseTiming;
import org.mate.mate10.dto.eval.EvalCase;
import org.mate.mate10.dto.eval.EvalReport;
import org.mate.mate10.dto.eval.MissItem;
import org.mate.mate10.service.RagEvalService;
import org.mate.mate10.service.RagService;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

@Service
@Slf4j
public class RagEvalServiceImpl implements RagEvalService {

    private final RagService ragService;
    private final ObjectMapper objectMapper;

    public RagEvalServiceImpl(RagService ragService, ObjectMapper objectMapper) {
        this.ragService = ragService;
        this.objectMapper = objectMapper;
    }

    @Override
    public EvalReport run() throws IOException {
        return run(null);
    }

    //进度入口,给异步任务使用
    @Override
    public EvalReport run(BiConsumer<Integer, Integer> onProgress) throws IOException {
        List<EvalCase> cases = loadCases();
        int total = cases.size();

        List<MissItem> misses = new ArrayList<>();
        List<CaseTiming> timings = new ArrayList<>(total);
        Map<String, int[]> stat = new HashMap<>();
        int hits = 0;

        for (int i = 0; i < total; i++) {
            EvalCase c = cases.get(i);
            long t0 = System.currentTimeMillis();

            String retrieved = ragService.retrieve(c.getQuestion());
            final String context = (retrieved == null) ? "" : retrieved;

            List<String> missing = c.getExpected().stream()
                    .filter(kw -> !context.contains(kw))
                    .toList();

            long cost = System.currentTimeMillis() - t0;
            timings.add(new CaseTiming(c.getId(), c.getQuestion(), cost));

            // 超过 10 秒就单独打一条 —— 整轮 219 秒时，只有这条日志能告诉你是谁拖的
            if (cost > 10_000L) {
                log.warn("[Eval] 慢题 [{}] {} 耗时 {} ms", c.getId(), c.getQuestion(), cost);
            }

            int[] s = stat.computeIfAbsent(c.getCategory(), k -> new int[2]);
            s[0]++;
            if (missing.isEmpty()) {
                hits++;
                s[1]++;
            } else {
                misses.add(new MissItem(c.getId(), c.getQuestion(), c.getCategory(), missing));
                log.warn("评测未命中 [{}] {} -> 缺失 {}", c.getId(), c.getQuestion(), missing);
            }

            // 若放在跑之前，前端会看到 1/25 时其实一题都没成，进度虚高。
            if (onProgress != null) {
                onProgress.accept(i + 1, total);
            }
        }

        EvalReport r = new EvalReport();
        r.setTotal(total);
        r.setHits(hits);
        r.setHitRate(total == 0 ? 0 : (double) hits / total);
        r.setMisses(misses);
        r.setTimings(timings);

        Map<String, String> byCat = new LinkedHashMap<>();
        stat.forEach((k, v) -> byCat.put(k, v[1] + "/" + v[0]));
        r.setByCategory(byCat);
        return r;
    }

    @Override
    public int caseCount() throws IOException {
        return loadCases().size();
    }

    private List<EvalCase> loadCases() throws IOException {
        try (InputStream in = getClass().getResourceAsStream("/eval/qa-set.json")) {
            if (in == null) throw new IllegalStateException("找不到 /eval/qa-set.json");
            return objectMapper.readValue(in, new TypeReference<List<EvalCase>>() {});
        }
    }
}