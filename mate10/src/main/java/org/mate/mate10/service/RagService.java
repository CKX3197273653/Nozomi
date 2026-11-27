package org.mate.mate10.service;

import org.mate.mate10.dto.rag.RetrievalHit;

import java.nio.file.Path;
import java.util.List;

public interface RagService {

    /**
     * 入库时写入 metadata 的来源键。
     *
     * <p>入库（Milvus metadata 的 JSON 键）、关键词索引（Lucene 的 stored field）、
     * 检索展示（【依据：xxx】前缀）三处必须用同一个键，所以提到接口上做单一来源。
     * 各写一份字符串字面量，改一处漏一处时不会有编译错误。</p>
     */
    String SOURCE_KEY = "source";

    void addDocument(Path filePath);
    void addDocuments(List<Path> filePaths);
    void addText(String text);

    /**
     * 入库并标注来源。
     *
     * <p>为什么必须有 source：Milvus 的 metadata 字段是 JSON 且默认就存在，
     * 但只有入库时写进去，检索时才能回填。不写 = 永远答不出"依据哪份文件"。</p>
     *
     * @param source 来源标识（一般是文件名），null 表示未标注
     */
    void addText(String text, String source);

    String ask(String question);
    void clearKnowledgeBase();

    /**
     * 检索并返回结构化命中（正文 + 来源）。
     *
     * <p>给需要"分开处理正文和出处"的调用方用（例如前端要单独渲染依据列表）。
     * 只要文本的调用方继续用 {@link #retrieve(String)}。</p>
     */
    List<RetrievalHit> retrieveHits(String question);

    String retrieve(String question);
    String qcAsk(String question);
}