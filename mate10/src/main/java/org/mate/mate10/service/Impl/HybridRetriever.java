package org.mate.mate10.service.Impl;

import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.store.embedding.EmbeddingSearchRequest;
import dev.langchain4j.store.embedding.EmbeddingStore;
import lombok.extern.slf4j.Slf4j;
import org.mate.mate10.config.RagProperties;
import org.mate.mate10.dto.rag.RetrievalHit;
import org.mate.mate10.service.RagService;
import org.mate.mate10.service.Reranker;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.function.Supplier;

@Slf4j
@Component
public class HybridRetriever {

    private static final int RRF_K = 60;

    @Autowired
    private EmbeddingModel embeddingModel;

    @Autowired
    private EmbeddingStore<TextSegment> embeddingStore;

    @Autowired
    private LuceneIndexer luceneIndexer;

    @Autowired(required = false)
    private Reranker reranker;

    private final RagProperties ragProperties;

    public HybridRetriever(RagProperties ragProperties) {
        this.ragProperties = ragProperties;
    }

    //返回融合后的chunk（带来源）
    public List<RetrievalHit> retrieve(String question) {
        int topK = ragProperties.getTopk();
        RagProperties.Rerank rerankCfg = ragProperties.getRerank();
        boolean rerankOn = reranker != null;

        int recallK = rerankOn ? topK * rerankCfg.getRecallFactor() : topK;

        //向量检索
        List<RetrievalHit> vectorHits = vectorSearch(question, recallK);

        //混合检索关闭 → 直接返回向量结果
        if (!ragProperties.isHybridEnabled()) {
            return rerankOn ? safeRerank(question, vectorHits, topK, () -> limit(vectorHits, topK)) : vectorHits;
        }
        //关键词检索
        List<RetrievalHit> keywordHits = luceneIndexer.search(question, recallK);
        //合并去重
        List<RetrievalHit> candidates = dedup(vectorHits, keywordHits);
        //重排
        if (rerankOn) {
            List<RetrievalHit> ranked = safeRerank(question, candidates, topK, () -> rrfFuse(vectorHits, keywordHits));
            log.info("[Hybrid] 召回 {} 条（向量 {} + 关键词 {}）→ 去重 {} 条 → 重排取 {} 条，其中带来源 {} 条",
                    vectorHits.size() + keywordHits.size(), vectorHits.size(),
                    keywordHits.size(), candidates.size(), ranked.size(),
                    ranked.stream().filter(RetrievalHit::hasSource).count());
            return ranked;
        }

        //RRF 融合
        return rrfFuse(vectorHits, keywordHits);
    }

    /*
    * 精排兜底包装
    * reranker整条链路里唯一可能在运行期间整段抛出异常的环节
    * */
    private List<RetrievalHit> safeRerank(String question, List<RetrievalHit> candidates, int topK,
                                          Supplier<List<RetrievalHit>> fallback) {
        try {
            //Reranker 只吃纯文本（接口就是 List<String>）—— 传进去前把来源摘掉，
            //出来后按正文映射回来源。不改 Reranker 接口，避免动 ONNX 那条已经跑通的链路
            Map<String, RetrievalHit> byText = new LinkedHashMap<>();
            for (RetrievalHit h : candidates) {
                byText.putIfAbsent(h.text(), h);
            }
            List<String> ranked = reranker.rerank(question, new ArrayList<>(byText.keySet()), topK);
            if (ranked == null || ranked.isEmpty()) {
                log.warn("[Hybrid] 重排返回空（候选 {} 条），回退", candidates.size());
                return fallback.get();
            }
            //重排若改写了正文（trim/截断），映射会失败 → 来源丢失。留痕，不静默
            long unmatched = ranked.stream().filter(t -> !byText.containsKey(t)).count();
            if (unmatched > 0) {
                log.warn("[Hybrid] 重排后 {} 条命中未能映射回来源（正文被改写？）", unmatched);
            }
            return ranked.stream()
                    .map(t -> byText.getOrDefault(t, RetrievalHit.of(t, null)))
                    .toList();
        } catch (Exception e) {
            log.warn("[Hybrid] 重排异常，回退（候选 {} 条）：{}", candidates.size(), e.getMessage());
            return fallback.get();
        }
    }

    //截断到 topK（混合检索关闭且精排失败时的回退物）
    private List<RetrievalHit> limit(List<RetrievalHit> list, int topK) {
        if (list.size() <= topK) {
            return list;
        }
        return new ArrayList<>(list.subList(0, topK));
    }

    private List<RetrievalHit> vectorSearch(String question, int topK) {
        try {
            Embedding q = embeddingModel.embed(question).content();
            EmbeddingSearchRequest req = EmbeddingSearchRequest.builder()
                    .queryEmbedding(q)
                    .maxResults(topK)
                    .build();
            return embeddingStore.search(req).matches().stream()
                    .map(m -> RetrievalHit.of(m.embedded().text(), sourceOf(m.embedded())))
                    .toList();
        } catch (Exception e) {
            log.warn("[Hybrid] 向量检索失败：{}", e.getMessage());
            return List.of();
        }
    }

    //拿不到来源就返回 null（不加"未标注"字样，展示层自己决定降级方式）
    private static String sourceOf(TextSegment seg) {
        if (seg.metadata() == null || !seg.metadata().containsKey(RagService.SOURCE_KEY)) {
            return null;
        }
        return seg.metadata().getString(RagService.SOURCE_KEY);
    }

    //按文本去重，保留首次出现顺序
    @SafeVarargs
    private List<RetrievalHit> dedup(List<RetrievalHit>... lists) {
        Map<String, RetrievalHit> seen = new LinkedHashMap<>();
        for (List<RetrievalHit> list : lists) {
            for (RetrievalHit h : list) {
                seen.putIfAbsent(h.text(), h);
            }
        }
        return new ArrayList<>(seen.values());
    }

    //RRF 融合：score(d) = Σ 1 / (k + rank_i(d))
    @SafeVarargs
    private List<RetrievalHit> rrfFuse(List<RetrievalHit>... lists) {
        Map<String, Double> score = new LinkedHashMap<>();
        Map<String, RetrievalHit> byText = new LinkedHashMap<>();
        for (List<RetrievalHit> list : lists) {
            for (int i = 0; i < list.size(); i++) {
                RetrievalHit h = list.get(i);
                score.merge(h.text(), 1.0 / (RRF_K + i + 1), Double::sum);
                byText.putIfAbsent(h.text(), h);
            }
        }
        return score.entrySet().stream()
                .sorted(Map.Entry.<String, Double>comparingByValue().reversed())
                .limit(ragProperties.getTopk())
                .map(e -> byText.get(e.getKey()))
                .toList();
    }
}