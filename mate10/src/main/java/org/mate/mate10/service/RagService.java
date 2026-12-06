package org.mate.mate10.service;

import org.mate.mate10.dto.rag.NamedText;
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

    /**
     * 数据的「出身」键：区分内置文档与用户上传。
     *
     * <p>存在的唯一理由：让「重新装载内置」只替换内置那部分，不去误伤上传的数据。
     * 没有它就只能全清 —— 那正是之前"点一下初始化，上传的全没了"的根因。</p>
     */
    String ORIGIN_KEY = "origin";

    /** 内置：来自 classpath:knowledge/，重新装载时整批替换。 */
    String ORIGIN_BUILTIN = "builtin";

    /** 上传：用户通过 /rag/upload 传入，重新装载内置时不受影响。 */
    String ORIGIN_UPLOAD = "upload";

    void addDocument(Path filePath);
    void addDocuments(List<Path> filePaths);
    void addText(String text);

    /**
     * 入库并标注来源（按上传处理）。
     *
     * <p>为什么必须有 source：Milvus 的 metadata 字段是 JSON 且默认就存在，
     * 但只有入库时写进去，检索时才能回填。不写 = 永远答不出"依据哪份文件"。</p>
     *
     * @param source 来源标识（一般是文件名），null 表示未标注
     */
    void addText(String text, String source);

    /**
     * 入库并同时标注来源与出身。
     *
     * @param origin {@link #ORIGIN_BUILTIN} 或 {@link #ORIGIN_UPLOAD}
     */
    void addText(String text, String source, String origin);

    String ask(String question);

    /** 全清：内置与上传一起删，不可恢复。 */
    void clearKnowledgeBase();

    /**
     * 只删内置（origin=builtin）的块，上传的一律保留。
     *
     * <p>注意边界：老数据没有 origin 字段，本方法**匹配不到它们**。
     * 所以第一次切换到这套逻辑时必须先「清空全部」一次，让新数据带上 origin。</p>
     */
    void clearBuiltinKnowledge();

    int replaceBuiltinKnowledge(List<NamedText> docs);

    /**
     * 检索并返回结构化命中（正文 + 来源）。
     *
     * <p>给需要"分开处理正文和出处"的调用方用（例如前端要单独渲染依据列表）。
     * 只要文本的调用方继续用 {@link #retrieve(String)}。</p>
     */
    List<RetrievalHit> retrieveHits(String question);

    /**
     * 把命中拼成注入给模型的资料正文（含【依据】汇总行 + 每段出处）。
     *
     * <p>提到接口上而不是留在实现里：上下文构建需要「结构化依据」+「同一批资料」，
     * 若它自己再拼一遍，拼接规则就有两份，改一处漏一处。</p>
     *
     * @return 空命中返回 null（调用方据此判断"要不要注入"）
     */
    String format(List<RetrievalHit> hits);

    String retrieve(String question);
    String qcAsk(String question);
}