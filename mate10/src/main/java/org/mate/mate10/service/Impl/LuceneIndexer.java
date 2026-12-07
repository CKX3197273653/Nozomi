package org.mate.mate10.service.Impl;

import dev.langchain4j.data.segment.TextSegment;
import lombok.extern.slf4j.Slf4j;
import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.TokenStream;
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.StoredField;
import org.apache.lucene.document.StringField;
import org.apache.lucene.document.TextField;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.index.Term;
import org.apache.lucene.queryparser.classic.MultiFieldQueryParser;
import org.apache.lucene.queryparser.classic.QueryParser;
import org.apache.lucene.search.BooleanClause;
import org.apache.lucene.search.BooleanQuery;
import org.apache.lucene.search.BoostQuery;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.search.TermQuery;
import org.apache.lucene.search.TopDocs;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;
import org.mate.mate10.dto.rag.RetrievalHit;
import org.mate.mate10.service.RagService;
import org.wltea.analyzer.lucene.IKAnalyzer;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
public class LuceneIndexer {

    private static final String F_TEXT = "text";
    private static final String F_UID  = "uid";
    //StoredField: 只存不索引。source 不参与打分, 只用来在命中后带出来源
    private static final String F_SOURCE = RagService.SOURCE_KEY;
    //origin 参与删除(deleteDocuments(Term)), 所以必须是可检索字段
    private static final String F_ORIGIN = RagService.ORIGIN_KEY;

    private static final Pattern ID_PATTERN = Pattern.compile("[A-Za-z]\\d{4,}");
    private static final float ID_BOOST = 5.0f;

    private final Directory directory;
    private final Analyzer analyzer;
    //刻意【不】长期持有 IndexWriter：writer 一旦写失败会进入 tragic 状态，
    //之后所有写入都抛 AlreadyClosedException，只能重启进程才能恢复。
    //改成每次写操作现开现关（见 writeWith），writer 就不会跨操作携带故障状态。

    public LuceneIndexer(String indexDir) throws Exception {
        Files.createDirectories(Paths.get(indexDir));
        this.directory = FSDirectory.open(Paths.get(indexDir));
        this.analyzer = new IKAnalyzer(true);
        //这里不再预先创建空索引：目录第一次真正写入时才由 writeWith 生成 segments 文件
        log.info("[Lucene] 索引目录：{}", Paths.get(indexDir).toAbsolutePath());
    }
    //Milvus写入时同步批量写入
    public synchronized void addAll(List<TextSegment> segments) {
        if (segments == null || segments.isEmpty()) {
            return;
        }
        try {
            writeWith(w -> {
                for (TextSegment seg : segments) {
                    String uid = uidOf(seg);
                    Document doc = new Document();
                    doc.add(new StringField(F_UID, uid, Field.Store.YES));
                    doc.add(new TextField(F_TEXT, seg.text(), Field.Store.YES));
                    String source = (seg.metadata() == null || !seg.metadata().containsKey(RagService.SOURCE_KEY))
                            ? null
                            : seg.metadata().getString(RagService.SOURCE_KEY);
                    if (source != null && !source.isBlank()) {
                        doc.add(new StoredField(F_SOURCE, source));
                    }
                    String origin = (seg.metadata() == null || !seg.metadata().containsKey(RagService.ORIGIN_KEY))
                            ? null
                            : seg.metadata().getString(RagService.ORIGIN_KEY);
                    if (origin != null && !origin.isBlank()) {
                        doc.add(new StringField(F_ORIGIN, origin, Field.Store.YES));
                    }
                    //updateDocument 而不是 addDocument：同一块重复入库只保留一份。
                    //「重新初始化」反复写入相同文本时，add 会堆出重复块；
                    //它也顺带兜住 deleteByOrigin 失败的情况 —— 下次写入直接覆盖，不产生重复。
                    w.updateDocument(new Term(F_UID, uid), doc);
                }
            });
            log.info("[Lucene] 写入 {} 个分块", segments.size());
        } catch (Exception e) {
            log.error("[Lucene] 写入失败", e);
            //不用 rollback：writer 已在 writeWith 里关闭，未提交的变更随之丢弃，
            //下一次写操作会拿到全新的 writer，不会再撞 tragic 状态
            throw new IllegalStateException("Lucene 关键词索引写入失败（" + segments.size() + " 个分块）", e);
        }
    }

    public synchronized List<RetrievalHit> search(String question, int topK) {
        List<RetrievalHit> result = new ArrayList<>();
        if (question == null || question.isBlank()) {
            return result;
        }
        //索引目录可能从未写入过（segments 文件由 writeWith 生成），此时 DirectoryReader.open 会抛
        //IndexNotFoundException；先判存在，把它和「空索引」归成同一条可读日志，而不是靠异常兜底
        try {
            if (!DirectoryReader.indexExists(directory)) {
                log.warn("[Lucene] 索引为空，跳过关键词检索（需要重新初始化知识库）");
                return result;
            }
        } catch (Exception e) {
            log.warn("[Lucene] 检查索引是否存在失败：{}", e.getMessage());
            return result;
        }

        try (DirectoryReader reader = DirectoryReader.open(directory)) {
            if (reader.numDocs() == 0) {
                log.warn("[Lucene] 索引为空，跳过关键词检索（需要重新初始化知识库）");
                return result;
            }

            IndexSearcher searcher = new IndexSearcher(reader);
            QueryParser parser = new MultiFieldQueryParser(new String[]{F_TEXT}, analyzer);
            parser.setDefaultOperator(QueryParser.Operator.OR);

            log.info("[Lucene] 分词结果：{}", analyze(question));

            Query query = parser.parse(QueryParser.escape(question));

            List<String> ids = new ArrayList<>();
            Matcher m = ID_PATTERN.matcher(question);
            while (m.find()) {
                ids.add(m.group().toLowerCase());
            }
            if (!ids.isEmpty()) {
                BooleanQuery.Builder builder = new BooleanQuery.Builder();
                builder.add(query, BooleanClause.Occur.SHOULD);
                for (String id : ids) {
                    builder.add(
                            new BoostQuery(new TermQuery(new Term(F_TEXT, id)), ID_BOOST),
                            BooleanClause.Occur.SHOULD);
                }
                query = builder.build();
                log.info("[Lucene] 标识符增强：{}（boost {}）", ids, ID_BOOST);
            }

            TopDocs topDocs = searcher.search(query, topK);
            for (ScoreDoc sd : topDocs.scoreDocs) {
                Document doc = searcher.doc(sd.doc);
                //老索引没有 F_SOURCE → of() 收敛成 null，调用方拿到 hasSource()=false
                result.add(RetrievalHit.of(doc.get(F_TEXT), doc.get(F_SOURCE)));
            }
            log.info("[Lucene] 关键词检索命中 {} 条", result.size());

        } catch (Exception e) {
            log.warn("[Lucene] 检索失败：{}", e.getMessage());
        }
        return result;
    }

    public synchronized void clear() {
        try {
            writeWith(IndexWriter::deleteAll);
            log.info("[Lucene] 索引已清空");
        } catch (Exception e) {
            log.error("[Lucene] 清空失败", e);
            throw new IllegalStateException("Lucene 关键词索引清空失败", e);
        }
    }

    /**
     * 只删指定出身的文档（内置/上传）。
     *
     * <p>和 {@link #clear()} 的区别：clear 是 deleteAll，这个是按 Term 删。
     * 老索引里的文档没有 origin 字段，删不到 —— 与 Milvus 侧行为一致（同一份数据两边要么一起留要么一起删）。</p>
     */
    public synchronized void deleteByOrigin(String origin) {
        if (origin == null || origin.isBlank()) {
            return;
        }
        try {
            writeWith(w -> w.deleteDocuments(new Term(F_ORIGIN, origin)));
            log.info("[Lucene] 已删除 origin={} 的文档", origin);
        } catch (Exception e) {
            log.error("[Lucene] 按 origin 删除失败：{}", origin, e);
            throw new IllegalStateException("Lucene 按 origin=" + origin + " 删除失败", e);
        }
    }

    private static String uidOf(TextSegment seg) {
        return Integer.toHexString(seg.text().hashCode());
    }

    public List<String> analyze(String text) {
        List<String> terms = new ArrayList<>();
        try (TokenStream ts = analyzer.tokenStream(F_TEXT, text)) {
            CharTermAttribute attr = ts.addAttribute(CharTermAttribute.class);
            ts.reset();
            while (ts.incrementToken()) {
                terms.add(attr.toString());
            }
            ts.end();
        } catch (Exception e) {
            log.warn("[Lucene] 分词失败：{}", e.getMessage());
        }
        return terms;
    }

    //写操作一律「现开现关」：每次 new IndexWriter，try-with-resources 结束时 commit + close。
    //好处一：失败无需 rollback —— 未提交的变更随 close 一起丢弃，索引回到上次 commit 的干净状态。
    //好处二：writer 不再跨操作存活，tragic 状态这类「一次失败让后续写入全废」的问题从结构上消失。
    //代价：每次写多一次 open/close（几十毫秒），而写操作只发生在初始化/上传，可忽略。
    private interface WriterAction {
        void apply(IndexWriter writer) throws Exception;
    }

    private void writeWith(WriterAction action) throws Exception {
        IndexWriterConfig cfg = new IndexWriterConfig(analyzer);
        cfg.setOpenMode(IndexWriterConfig.OpenMode.CREATE_OR_APPEND);
        try (IndexWriter w = new IndexWriter(directory, cfg)) {
            action.apply(w);
            w.commit();
        }
    }

    public void close() throws Exception {
        //writer 已不再常驻，这里只需释放目录与分词器
        directory.close();
        analyzer.close();
    }
}