package org.mate.mate10.service.Impl;

import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.document.loader.FileSystemDocumentLoader;
import dev.langchain4j.data.document.parser.TextDocumentParser;
import dev.langchain4j.data.document.splitter.DocumentSplitters;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.ollama.OllamaChatModel;
import dev.langchain4j.store.embedding.EmbeddingMatch;
import dev.langchain4j.store.embedding.EmbeddingSearchRequest;
import dev.langchain4j.store.embedding.EmbeddingStore;
import dev.langchain4j.store.embedding.filter.MetadataFilterBuilder;
import lombok.extern.slf4j.Slf4j;
import org.mate.mate10.common.BizException;
import org.mate.mate10.common.ResultCode;
import org.mate.mate10.config.ChatModelFactory;
import org.mate.mate10.config.RagProperties;
import org.mate.mate10.dto.rag.NamedText;
import org.mate.mate10.dto.rag.RetrievalHit;
import org.mate.mate10.dto.rag.SourceStat;
import org.mate.mate10.service.RagService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Slf4j
@Service
public class RagServiceImpl implements RagService {

    //入库时间：排查"哪批数据是加 metadata 之前进的库"时唯一依据（老数据没有这个键）
    public static final String INGESTED_AT_KEY = "ingestedAt";
    private static final DateTimeFormatter TS_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    //文本转向量
    @Autowired
    private EmbeddingModel embeddingModel;
    //存储和检索向量数据,存储文本片段
    @Autowired
    private EmbeddingStore<TextSegment> embeddingStore;
    //调用模型回答
    @Autowired
    private ChatModelFactory chatModelFactory;
    @Autowired
    private HybridRetriever hybridRetriever;
    @Autowired
    private LuceneIndexer luceneIndexer;
    private final RagProperties ragProperties;

    public RagServiceImpl(RagProperties ragProperties) {
        this.ragProperties = ragProperties;
    }

    @Override
    public void addDocument(Path filePath) {
        Document document = FileSystemDocumentLoader.loadDocument(filePath, new TextDocumentParser());
        //loadDocument 只带 file_name / absolute_directory_path, 键名不统一
        //这里统一成 source: 检索/展示只认一个键, 免得后面到处判断"到底读哪个"
        Metadata metadata = document.metadata().copy()
                .put(SOURCE_KEY, filePath.getFileName().toString())
                .put(ORIGIN_KEY, ORIGIN_UPLOAD);
        storeDocument(Document.from(document.text(), metadata));
    }

    @Override
    public void addDocuments(List<Path> filePaths) {
        for (Path filePath : filePaths) {
            addDocument(filePath);
        }
    }

    @Override
    public void addText(String text) {
        addText(text, null);
    }

    @Override
    public void addText(String text, String source) {
        //两个参数的入口只代表"有来源"，出身默认按上传处理 ——
        //内置装载是唯一的特例，走三参数显式声明
        addText(text, source, ORIGIN_UPLOAD);
    }

    @Override
    public void addText(String text, String source, String origin) {
        Metadata metadata = new Metadata();
        if (source != null && !source.isBlank()) {
            metadata.put(SOURCE_KEY, source.trim());
        }
        if (origin != null && !origin.isBlank()) {
            metadata.put(ORIGIN_KEY, origin);
        }
        metadata.put(INGESTED_AT_KEY, LocalDateTime.now().format(TS_FORMAT));
        storeDocument(Document.from(text, metadata));
    }

    private void storeDocument(Document document) {
        List<TextSegment> segments = split(document);
        List<Embedding> embeddings = embeddingModel.embedAll(segments).content();
        embeddingStore.addAll(embeddings, segments);
        writeLucene(segments, "向量库已写入 " + segments.size() + " 块");
        log.info("[RAG] 入库 source={} origin={} 切块={} 原文={} 字",
                sourceOf(document.metadata()), originOf(document.metadata()),
                segments.size(), document.text().length());
    }

    //两库不是事务性的：Milvus 成功、Lucene 失败时，错误信息必须说清「哪一半已经落库」——
    //否则运维只看到「写入失败」，不知道该不该重建，也不知道现在检索是残缺的
    private void writeLucene(List<TextSegment> segments, String alreadyInMilvus) {
        try {
            luceneIndexer.addAll(segments);
        } catch (RuntimeException e) {
            throw new BizException(ResultCode.ERROR,
                    alreadyInMilvus + "，但关键词索引写入失败 —— 两库不一致，请重新初始化知识库", e);
        }
    }

    //切块规则只在这里判断一次：「按标题切」还是「按字符递归切」。
    //storeDocument 与 replaceBuiltinKnowledge 共用它，将来改切块策略只需改这一处。
    private List<TextSegment> split(Document document) {
        return ragProperties.isUseHeadingSplit()
                ? splitByHeading(document)
                : DocumentSplitters.recursive(
                        ragProperties.getChunkSize(),
                        ragProperties.getChunkOverlap())
                .split(document);
    }
    //按 markdown 二级标题切分,保证一个chunk只讲一个主题   长字段按照字符兜底切分
    private List<TextSegment> splitByHeading(Document document) {
        String text = document.text();
        //提取文档标题
        String title = "";
        int firstNewline = text.indexOf('\n');
        if (text.startsWith("#") && firstNewline > 0) {
            title = text.substring(0, firstNewline).strip();
        }

        String[] sections = Pattern.compile("(?=^## )", Pattern.MULTILINE).split(text);

        List<TextSegment> result = new ArrayList<>();
        for (String s : sections) {
            String t = s.strip();
            if (t.isEmpty()) continue;
            //H1 后面直接跟 "## " 时，正则会切出一段"只有标题行"的伪节（实测 11 字符、零正文）。
            //标题已由 title 拼进后面每一节，删它不丢信息；留着只会白占一个 topK 名额
            if (t.indexOf('\n') < 0) continue;

            String context = (t.startsWith("# ") || title.isEmpty())
                    ? t
                    : title + "\n\n" + t;
            if (context.length() <= ragProperties.getMaxChunkChars()) {
                result.add(TextSegment.from(context,document.metadata()));
            }else {
                //必须把 metadata 一起传下去：Document.from(context) 会造一个空 metadata，
                //长章节被兜底切分后 source 就丢了 —— 表现为"大文件里短章节能标来源、长章节标不出来"
                result.addAll(
                        DocumentSplitters.recursive(ragProperties.getMaxChunkChars(),50)
                                .split(Document.from(context, document.metadata()))
                );
            }
        }
        return result;
    }

    //日志用的来源展示：没标注就是"未标注"，不要让 null 打成 "null"
    private String sourceOf(Metadata metadata) {
        if (metadata == null) {
            return "未标注";
        }
        String source = metadata.getString(SOURCE_KEY);
        return (source == null || source.isBlank()) ? "未标注" : source;
    }

    //老数据没有这个键是正常现象：标成"未标注"而不是 "null"，日志里一眼能看出是切换前的存量
    private String originOf(Metadata metadata) {
        if (metadata == null) {
            return "未标注";
        }
        String origin = metadata.getString(ORIGIN_KEY);
        return (origin == null || origin.isBlank()) ? "未标注" : origin;
    }
    @Override
    public String ask(String question) {
        String context = retrieve(question);
        if (context == null || context.isEmpty()) {
            return chatModelFactory.getChatModel().chat(question);
        }

        String prompt = String.format("""
                使用以下信息回答问题：

                %s

                问题：%s

                如果信息中没有相关内容，请直接回答，不要编造。
                """, context, question);

        return chatModelFactory.getChatModel().chat(prompt);
    }

    @Override
    public List<RetrievalHit> retrieveHits(String question) {
        //混合检索(向量 + 关键词 + RRF融合)
        List<RetrievalHit> hits = hybridRetriever.retrieve(question);
        return hits == null ? List.of() : hits;
    }

    @Override
    public String retrieve(String question) {
        return format(retrieveHits(question));
    }

    @Override
    public String format(List<RetrievalHit> hits) {
        if (hits == null || hits.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        List<SourceStat> stats = SourceStat.of(hits);
        if (!stats.isEmpty()) {
            // 汇总行放最前面：Agent 页拿到的工具结果会被截断到 800 字符，
            // 只有开头这行能保证"依据几份、各几段"完整可见（后面的【依据：】可能被截掉）
            sb.append("【依据】")
                    .append(stats.stream()
                            .map(s -> s.source() + "(" + s.chunks() + "段)")
                            .collect(Collectors.joining("、")))
                    .append("\n\n");
        }
        sb.append(hits.stream().map(this::formatHit).collect(Collectors.joining("\n\n")));
        return sb.toString();
    }

    //把来源显式写进资料正文：模型看到的每一段都自带出处，回答时才可能引用它
    private String formatHit(RetrievalHit hit) {
        if (!hit.hasSource()) {
            return hit.text();
        }
        return "【依据：" + hit.source() + "】\n" + hit.text();
    }

    @Override
    public String qcAsk(String question) {
        long start = System.currentTimeMillis();
        String context = retrieve(question);
        String prompt = """
                你是一个专业的质量检测助手，请根据以下知识回答问题。
                
                %s
                
                问题：%s
                
                如果信息中没有相关内容，请直接回答，不要编造。
                """.formatted(
                (context == null || context.isEmpty()) ? "（无相关参考资料）" : context,
                question);
        String answer = chatModelFactory.getChatModel().chat(prompt);
        log.info("[RAG] qcAsk 完成，耗时 {} ms（检索资料 {} 字符）",
        System.currentTimeMillis() - start,
        context == null ? 0 : context.length());

        return answer;
    }

    @Override
    public void clearKnowledgeBase() {
        embeddingStore.removeAll();
        try {
            luceneIndexer.clear();
        } catch (RuntimeException e) {
            throw new BizException(ResultCode.ERROR,
                    "向量库已清空，但关键词索引清空失败 —— 检索可能仍命中旧内容，请重试清空", e);
        }
    }

    @Override
    public void clearBuiltinKnowledge() {
        //按 metadata 过滤删除,而不是全清 —— 这就是"重新装载内置不误伤上传"的全部实现
        embeddingStore.removeAll(MetadataFilterBuilder.metadataKey(ORIGIN_KEY)
                .isEqualTo(ORIGIN_BUILTIN));
        try {
            luceneIndexer.deleteByOrigin(ORIGIN_BUILTIN);
        } catch (RuntimeException e) {
            throw new BizException(ResultCode.ERROR,
                    "向量库已删除内置知识，但关键词索引删除失败 —— 两库不一致，请清空全部后重新初始化", e);
        }
        log.info("[RAG] 已清除内置知识(origin={}), 上传的知识保留", ORIGIN_BUILTIN);
    }
    @Override
    public int replaceBuiltinKnowledge(List<NamedText> docs) {
        if (docs == null || docs.isEmpty()) {
            throw new BizException(ResultCode.BAD_REQUEST,
                    "内置知识为空，已放弃替换（旧数据保持原样）");
        }

        //  纯计算阶段：切块 + 向量化，全程不碰库。
        //    这里是最可能因网络/API 失败的地方，排在清空之前 —— 失败时旧知识一个块都没少。
        String ingestedAt = LocalDateTime.now().format(TS_FORMAT);
        List<TextSegment> segments = new ArrayList<>();
        for (NamedText d : docs) {
            Metadata metadata = new Metadata();
            metadata.put(SOURCE_KEY, (d.name() == null || d.name().isBlank()) ? "未命名" : d.name());
            metadata.put(ORIGIN_KEY, ORIGIN_BUILTIN);
            metadata.put(INGESTED_AT_KEY, ingestedAt);
            segments.addAll(split(Document.from(d.text(), metadata)));
        }
        if (segments.isEmpty()) {
            throw new BizException(ResultCode.ERROR,
                    "切块结果为 0，已放弃替换（旧数据保持原样）");
        }
        List<Embedding> embeddings = embeddingModel.embedAll(segments).content();

        //  到这里所有外部依赖都已经成功过，旧内置知识始终完好 —— 现在才清
        clearBuiltinKnowledge();

        //  写入：两库各一次批量调用，不再是 N 篇的循环
        embeddingStore.addAll(embeddings, segments);
        writeLucene(segments, "向量库已写入 " + segments.size() + " 块");

        log.info("[RAG] 内置知识整体替换完成：{} 篇 → {} 块（清空后一次性写入）",
                docs.size(), segments.size());
        return docs.size();
    }
}
