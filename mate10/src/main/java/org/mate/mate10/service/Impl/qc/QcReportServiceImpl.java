package org.mate.mate10.service.Impl.qc;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.response.ChatResponse;
import lombok.extern.slf4j.Slf4j;
import org.mate.mate10.common.*;
import org.mate.mate10.common.qc.QcReportStatus;
import org.mate.mate10.config.ChatModelFactory;
import org.mate.mate10.dto.AiAnalysisResult;
import org.mate.mate10.entity.qc.QcDefect;
import org.mate.mate10.entity.qc.QcProductionParam;
import org.mate.mate10.entity.qc.QcReport;
import org.mate.mate10.entity.qc.QcRootCause;
import org.mate.mate10.mapper.qc.QcDefectMapper;
import org.mate.mate10.mapper.qc.QcProductionParamMapper;
import org.mate.mate10.mapper.qc.QcReportMapper;
import org.mate.mate10.mapper.qc.QcRootCauseMapper;
import org.mate.mate10.repository.ReportMemoryRepository;
import org.mate.mate10.service.AnalyzeModelTagSource;
import org.mate.mate10.service.FileParseService;
import org.mate.mate10.service.InputFingerprintService;
import org.mate.mate10.service.qc.QcDefectService;
import org.mate.mate10.service.qc.QcProductionParamService;
import org.mate.mate10.service.qc.QcReportService;
import org.mate.mate10.service.qc.QcReportNoConflictResolver;
import org.mate.mate10.service.qc.QcRootCausePersistenceService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
public class QcReportServiceImpl implements QcReportService {
    @Autowired
    private QcReportMapper qcReportMapper;
    @Autowired
    private QcDefectService qcDefectService;
    @Autowired
    private QcProductionParamService qcProductionParamService;
    @Autowired
    private com.fasterxml.jackson.databind.ObjectMapper objectMapper;
    @Autowired
    private org.springframework.kafka.core.KafkaTemplate<String, String> kafkaTemplate;
    @Autowired
    private FileParseService fileParseService;
    @Autowired
    private ChatModelFactory chatModelFactory;
    @Autowired
    private CacheManager cacheManager;
    @Autowired
    private QcDefectMapper qcDefectMapper;
    @Autowired
    private QcProductionParamMapper qcProductionParamMapper;
    @Autowired
    private AiResultParser aiResultParser;
    @Autowired
    private QcAnalysisResultApplier analysisResultApplier;
    @Autowired
    private ReportMemoryRepository repository;
    @Autowired
    private QcReportNoConflictResolver conflictResolver;
    @Autowired
    private QcRootCauseMapper qcRootCauseMapper;
    @Autowired
    private QcRootCausePersistenceService rootCausePersistenceService;
    @Autowired
    private QcReportStatusMachine statusMachine;

    //输入指纹: 同一份「文件 + prompt + 解析器版本 + 模型」不重复分析
    @Autowired
    private InputFingerprintService inputFingerprintService;
    //模型标识来源(provider:modelName), 指纹必须认准分析真正用的那个 bean
    @Autowired
    private AnalyzeModelTagSource modelTagSource;

    //读取文件内容
    private String readFileContent(String fileUrl, String fileType) {
        java.nio.file.Path file = AttachmentResolver.resolve(fileUrl);
        return fileParseService.parseFileContent(file == null ? fileUrl : file.toString(), fileType);
    }

    //生效 prompt 的唯一 owner：短路算指纹与真正调 AI 必须吃【同一份】
    //否则将来改了 getDefaultAnalyzePrompt 而漏改另一处 → 指纹永远算不准 → 短路形同虚设
    private String resolvePrompt(String prompt) {
        return (prompt != null && !prompt.isEmpty()) ? prompt : getDefaultAnalyzePrompt();
    }

    //调用AI识别缺陷
    private String callAiForAnalysis(Long reportId, String fileContent, String prompt) {
        //空值检查必须放在 try 外面: 这是「输入不合格」, 不是「AI 调用失败」
        //放在 try 里会被下面的 catch 包成「AI 缺陷识别失败」, 真因只能去 Caused by 里翻
        //用 IllegalArgumentException: 文件被删/路径配错/永久缺失都是确定性的, 重试再多次也不会变
        // -> KafkaConfig 的 addNotRetryableExceptions 已登记它 -> 1 次失败直接进死信
        if (fileContent == null || fileContent.isEmpty()) {
            throw new IllegalArgumentException(
                    "文件内容为空，无法分析（PDF/Word 可能不存在或解析失败）");
        }
        try {
            String finalPrompt = resolvePrompt(prompt);
            log.debug("AI分析：Prompt长度={}, 文件内容长度={}", finalPrompt.length(), fileContent.length());
            //构建完整消息
            String fullMessage = finalPrompt + "\n\n【质检报告内容】\n" + fileContent;
            ChatMessage userMessage = UserMessage.from(fullMessage);
            ChatResponse response = chatModelFactory.getChatModel().chat(userMessage);
            String aiResponse = response.aiMessage().text();
            log.debug("AI分析: 返回结果长度" + (aiResponse != null ? aiResponse.length() : 0));
            //返回AI解析
            return aiResponse;
        } catch (Exception e) {
            log.error("AI分析: 缺陷识别失败 {}", e.getMessage(), e);
            throw new IllegalStateException("AI 缺陷识别失败", e);
        }
    }

    private String getDefaultAnalyzePrompt() {
        return "你是一个专业的质量检测分析师。请分析以下质检报告内容，识别其中的缺陷信息。\n\n" +
                "【任务要求】\n" +
                "请从报告中提取所有缺陷信息，包括：\n" +
                "1. 缺陷类型（如：划痕、裂纹、色差、毛刺、变形等）\n" +
                "2. 缺陷位置（如：左侧、底部、边缘等）\n" +
                "3. 严重程度（LOW/MEDIUM/HIGH/CRITICAL）\n" +
                "4. 缺陷描述（简要描述缺陷情况）\n" +
                "5. 置信度（0-100，表示识别的准确程度）\n\n" +
                "只输出下面这一个 JSON 对象，不要输出任何解释、标题、Markdown 代码块或前后缀文字 \n" +
                "【输出格式】\n" +
                " 只输出下面这一个 JSON 对象,不要输出任何解释/标题/Markdown 代码块 \n" +
                "{\n" +
                "  \"defects\": [\n" +
                "    {\n" +
                "      \"defectType\": \"缺陷类型\",\n" +
                "      \"defectPosition\": \"缺陷位置\",\n" +
                "      \"severity\": \"严重程度\",\n" +
                "      \"description\": \"缺陷描述\",\n" +
                "      \"confidence\": 95.0\n" +
                "    }\n" +
                "  ],\n" +
                "  \"params\": {\n" +
                "    \"temperature\": 1480.0,\n" +
                "    \"pressure\": 122.0,\n" +
                "    \"humidity\": 43.0,\n" +
                "    \"speed\": 24.0,\n" +
                "    \"operator\": \"操作员姓名\",\n" +
                "    \"remark\": \"工艺异常的直接线索,如'浇注温度超上限 40°C'\"\n" +
                "  }\n" +
                "}\n\n" +
                "【params 的规则】\n" +
                "1. 只填报告中【明确写出】的数值;没写的字段填 null,绝对不要编造\n" +
                "2. 单位:温度 °C、压力 MPa、湿度 %、速度 rpm\n" +
                "3. 如果整份报告都没有生产参数,params 输出 null\n\n" +
                "如果报告中没有发现缺陷,defects 输出空数组 []";
    }

    private String cleanJsonResponse(String response) {
        if (response == null) return "{}";
        String s = response.trim();

        if (s.contains("```json")) {
            s = s.substring(s.indexOf("```json") + 7);
            int end = s.indexOf("```");
            if (end > 0) s = s.substring(0, end);
        } else if (s.contains("```")) {
            s = s.substring(s.indexOf("```") + 3);
            int end = s.indexOf("```");
            if (end > 0) s = s.substring(0, end);
        }

        int start = s.indexOf('{');
        int end2 = s.lastIndexOf('}');
        if (start >= 0 && end2 > start) {
            s = s.substring(start, end2 + 1);
        }

        log.debug("AI分析:清理后的JSON长度={}", s.length());
        return s.trim();
    }

    private String getTextOrDefault(com.fasterxml.jackson.databind.JsonNode node,
                                    String fieldName, String defaultValue) {
        if (node.has(fieldName) && !node.get(fieldName).isNull()) {
            return node.get(fieldName).asText();
        }
        return defaultValue;
    }

    //增删改查
    @Override
    @EvictQcCache
    public Long createReport(QcReport report) {
        //初始状态唯一入口:无视客户端传的status,杜绝"生来COMPLETED"
        report.setStatus(QcReportStatus.PENDING.name());
        // 以下字段客户端传什么都不算，一律清零交给服务端/数据库：
        //   id          —— @TableId(AUTO) 只对 null 生效；id 非空会【原样插入】，可指定主键甚至覆盖别人的行
        //   createTime / updateTime —— DB 上是 DEFAULT CURRENT_TIMESTAMP，传值反而会伪造时间
        //   totalDefects / deleted  —— 派生列，DB 默认 0；客户端塞个 99 会污染统计
        // 注：insert-strategy 未配置 = 默认 NOT_NULL，置 null 即"不出现在 INSERT 语句里"
        report.setId(null);
        report.setCreateTime(null);
        report.setUpdateTime(null);
        report.setTotalDefects(null);
        report.setDeleted(null);
        try {
            qcReportMapper.insert(report);
        } catch (DuplicateKeyException e) {
            //编号唯一性靠 DB(uk_report_no),冲突后再诊断"是谁占着",不做事前预检
            log.warn("[Conflict] 报告编号 {} 插入冲突: {}", report.getReportNo(),
                    e.getMostSpecificCause().getMessage());
            throw new IllegalStateException(conflictHint(report.getReportNo()));
        }
        return report.getId();
    }

    //冲突文案:查得到就用人话,查不到给最朴素的兜底
    private String conflictHint(String reportNo) {
        String hint = conflictResolver.explain(reportNo);
        return hint == null ? "报告编号 " + reportNo + " 已存在" : hint;
    }

    @Override
    @EvictQcCache
    public boolean updateReport(QcReport report) {
        return qcReportMapper.updateById(report) > 0;
    }

    //归档为删除报告的默认动作
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteReport(Long id,Long  operatorId) {
        if (id == null) return false;
        boolean ok = qcReportMapper.update(null,
                new LambdaUpdateWrapper<QcReport>()
                        .set(QcReport::getDeleted, 1)
                        .set(QcReport::getArchiveTime, LocalDateTime.now())
                        .set(QcReport::getArchivedBy, operatorId)
                        .eq(QcReport::getId, id)) > 0;
        evictQcCache();
        log.info("[Archive] 归档报告 id={} 操作人={}", id, operatorId);
        return ok;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean unarchiveReport(Long id,Long operatorId){
        if (id == null) return false;
        //update(null, wrapper.set(deleted,0)); MP 会给Update 自动追加deleted = 0 -> 已归档行匹配不到 -> 静默失效
        boolean ok =qcReportMapper.unarchiveRawById(id) > 0;
        evictQcCache();
        log.info("[Unarchive] 取消归档 id={} 操作人={} -> {}",id,operatorId,ok ? "成功":"无变化(报告不存在或未归档)");
        return ok;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean purgeReport(Long id) {
        if (id == null) return false;
        QcReport raw = qcReportMapper.selectRawById(id);
        if (raw == null) return false;
        qcDefectMapper.delete(new LambdaQueryWrapper<QcDefect>()
                .eq(QcDefect::getReportId, id));
        qcProductionParamMapper.delete(new LambdaQueryWrapper<QcProductionParam>()
                .eq(QcProductionParam::getReportId, id));
        //物理删主表
        boolean ok = qcReportMapper.deleteRawById(id) > 0;
        if (ok){
            //决策:qc_severity_log 刻意不删 —— 它冗余存了 report_no,是"这个编号被复用过"的证据。
            //     代价是留孤儿行(report_id 指向已删报告);要串历史时按 report_no 查。
            log.info("[Purge] 报告 id={} 编号={} 已物理删除(等级日志按决策保留)", id, raw.getReportNo());
            deleteAttachmentFile(raw.getFileUrl());
            purgeMemory(raw.getReportNo());
        }
        evictQcCache();
        return ok;
    }

    private void deleteAttachmentFile(String fileUrl) {
        if (!StringUtils.hasText(fileUrl)) return;
        java.nio.file.Path file = AttachmentResolver.resolve(fileUrl);
        if (file == null) {
            log.warn("[Purge] 附件解析不到实体文件(旧格式 /files/x 已按 uploads/qc/x 探测过，仍不存在),跳过清理: {}", fileUrl);
            return;
        }
        try {
            boolean deleted = java.nio.file.Files.deleteIfExists(file);
            log.info("[Purge] 删除附件 {} → {}", file, deleted ? "成功" : "文件不存在");
        } catch (Exception e) {
            log.warn("[Purge] 删除附件失败(不影响数据): {} , {}", fileUrl, e.getMessage());
        }
    }

    //清理结论档案(report_memory)
    //report_no是业务编号,可能被重复使用,不清会在ChatContextBUilder读到上一个旧结论
    //chat_message是用户会话资产,report_no删除会破坏别人会话的完整性
    private void purgeMemory(String reportNo) {
        if (!StringUtils.hasText(reportNo)) return;
        try{
            long deleted = repository.deleteByReportNo(reportNo);
            log.info("[Purge] 清理结论档案 reportNo={} 共 {} 条", reportNo,deleted);
        }catch (Exception e){
            log.warn("[Purge] 清理结论档案失败 reportNo={} , {}", reportNo, e.getMessage());
        }
    }


    private void evictQcCache() {
        // RedisConfig 配了 immediateWrites，clear() 会立即同步执行
        cacheManager.getCache("qcStats").clear();
        cacheManager.getCache("qcDetail").clear();
    }

    @Override
    @Cacheable(cacheNames = "qcDetail", key = "'report:' + #id", unless = "#result == null ")
    public QcReport getById(Long id) {
        return qcReportMapper.selectById(id);
    }


    @Override
    public Page<QcReport> pageList(int pageNum, int pageSize,
                                   String reportNo, String productName,
                                   String productBatch, String productionLine,
                                   String status) {
        //创建分页对象
        Page<QcReport> page = new Page<>(pageNum, pageSize);
        //查询条件
        LambdaQueryWrapper<QcReport> wrapper = new LambdaQueryWrapper<>();
        //动态条件(非空)
        if (StringUtils.hasText(reportNo)) wrapper.like(QcReport::getReportNo, reportNo);
        if (StringUtils.hasText(productName)) wrapper.like(QcReport::getProductName, productName);
        if (StringUtils.hasText(productBatch)) wrapper.like(QcReport::getProductBatch, productBatch);
        if (StringUtils.hasText(productionLine)) wrapper.like(QcReport::getProductionLine, productionLine);
        if (StringUtils.hasText(status)) wrapper.eq(QcReport::getStatus, status);
        //排序
        wrapper.orderByDesc(QcReport::getCreateTime);
        //分页查询
        return qcReportMapper.selectPage(page, wrapper);
    }

    @Override
    public List<QcReport> getByProductName(String productName) {
        return qcReportMapper.selectByProductName(productName);
    }

    //归档分页:走手写 SQL,Wrapper 会被 @TableLogic 自动补 deleted=0 -> 永远查不到归档行
    @Override
    public Page<QcReport> pageArchived(int pageNum, int pageSize, String reportNo, String productName) {
        Page<QcReport> page = new Page<>(pageNum, pageSize);
        //分页插件把结果塞回传入的 IPage,total 才是真值
        qcReportMapper.selectArchivedPage(page,
                StringUtils.hasText(reportNo) ? reportNo.trim() : null,
                StringUtils.hasText(productName) ? productName.trim() : null);
        return page;
    }

    @Override
    public QcReport getArchivedById(Long id) {
        if (id == null) return null;
        return qcReportMapper.selectArchivedDetail(id);
    }

    @Override
    public List<QcReport> getByStatus(String status) {
        return qcReportMapper.selectByStatus(status);
    }


    @Override
    @EvictQcCache
    public boolean updateStatus(Long id, String status) {
        //白名单 + CAS都在状态机里
        return statusMachine.transition(id, status);
    }

    //发送Kafka消息（只发消息不写库，因此无需失效缓存）
    @Override
    public void sendAnalyzeTask(Long reportId, String fileUrl, String fileType, String prompt, boolean force) {
        try {
            java.util.Map<String, Object> msgMap = new java.util.HashMap<>();
            msgMap.put("reportId", reportId);
            msgMap.put("fileUrl", fileUrl);
            msgMap.put("fileType", fileType);
            msgMap.put("prompt", prompt);
            //force 随消息走: 手动重分析要能突破指纹短路, 否则用户点了"重新分析"却什么都没发生
            msgMap.put("force", force);

            String json = objectMapper.writeValueAsString(msgMap);

            // key 用 reportId：同一报告的消息恒定落同一分区 → 分区内有序
            // （原来 send(topic, json) 无 key，sticky/轮询分摊，扩分区后会丢顺序）
            kafkaTemplate.send("qc-report-topic", String.valueOf(reportId), json)
                    .whenComplete((r, ex) -> {
                        if (ex == null && r != null) {
                            log.info("Kafka消息发送成功 reportId={} partition={} offset={}",
                                    reportId, r.getRecordMetadata().partition(),
                                    r.getRecordMetadata().offset());
                        } else {
                            log.error("Kafka消息发送失败 reportId={}", reportId, ex);
                        }
                    });
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new RuntimeException("Kafka序列化失败", e);
        }
    }

    //消费者 接受JSON字符串,解析后调用业务方法,Spring Kafka会自动来调用
    /* 告诉spring Kafka监听qc-report-topic主题,有消息自动调用 */
    @org.springframework.kafka.annotation.KafkaListener(topics = "qc-report-topic")
    /*参数是字符串不是Map,这是Kafka原始格式*/
    public void consumeAnalyzeTask(String messageJson) {
        Long reportId = null;
        try {
            java.util.Map<String, Object> msg = objectMapper.readValue(messageJson, java.util.Map.class);
            Object rid = msg.get("reportId");
            if (rid == null) {
                throw new IllegalArgumentException("消息缺少 reportId: " + messageJson);
            }
            reportId = ((Number) rid).longValue();

            String fileUrl = (String) msg.get("fileUrl");
            String fileType = (String) msg.get("fileType");
            String prompt = (String) msg.get("prompt");
            //旧消息(本次改动之前发出的)没有 force 字段 -> 按 false 处理, 走短路
            Object forceRaw = msg.get("force");
            boolean force = forceRaw instanceof Boolean b ? b : Boolean.parseBoolean(String.valueOf(forceRaw));

            log.info("Kafka消费者接收到消息 reportId={} force={}", reportId, force);
            processAnalyzeTask(reportId, fileUrl, fileType, prompt, force);
            log.info("Kafka消费者消息处理成功 reportId={}", reportId);
        } catch (IllegalArgumentException e) {
            //消息本身有问题(缺 reportId / 报告不存在): 重试再多次也没用 -> 交给 errorHandler 直接进死信
            log.error("[Kafka] 不可重试，直接进死信 reportId={} 原因={}", reportId, e.getMessage(), e);
            throw e;
        } catch (Exception e) {
            //不包装: 包一层 RuntimeException 会把真实类型遮蔽 -> addNotRetryableExceptions 精确匹配失效
            log.warn("[Kafka] 可重试，交由 errorHandler（重试耗尽后进死信）reportId={}", reportId, e);
            if (e instanceof RuntimeException re) {
                throw re;                       //保留原始类型
            }
            throw new RuntimeException(e);      //受检异常才需要包一层(方法签名没有 throws)
        }
    }

    //执行AI分析
    @Override
    @EvictQcCache
    public void processAnalyzeTask(Long reportId, String fileUrl, String fileType, String prompt, boolean force) {
        //报告不存在就失败,用了 selectById -> 已归档的报告查不到,正好符合"归档的报告不再重新分析"
        QcReport existing = (reportId == null) ? null : qcReportMapper.selectById(reportId);
        if (existing == null) {
            throw new IllegalArgumentException("报告不存在: reportId=" + reportId);
        }

        //生效 prompt 与文件路径都只解析一次: 短路算指纹和真正分析必须吃同一份输入
        String finalPrompt = resolvePrompt(prompt);
        java.nio.file.Path sourceFile = AttachmentResolver.resolve(fileUrl);
        String computedFp = null;

        // ===== 输入指纹短路 =====
        //必须放在 updateStatus(PROCESSING) 之前: 之后的话状态已被推进、update_time 已被改写, 短路洗不干净
        //三个条件缺一不可: 非 force / 状态是终态 / 库里有指纹
        if (force) {
            log.info("[Fingerprint] force=true 强制重算 reportId={} 原状态={}", reportId, existing.getStatus());
        } else if (!isTerminalStatus(existing.getStatus())) {
            log.info("[Fingerprint] 状态非终态({}), 不短路 reportId={}", existing.getStatus(), reportId);
        } else if (existing.getInputFingerprint() == null) {
            log.info("[Fingerprint] 库里无指纹(首次分析或历史数据), 不短路 reportId={}", reportId);
        } else if (sourceFile == null) {
            log.warn("[Fingerprint] 文件不可解析, 跳过短路 reportId={} fileUrl={}", reportId, fileUrl);
        } else {
            try {
                computedFp = inputFingerprintService.fingerprint(sourceFile, finalPrompt, modelTagSource.tag());
                if (computedFp.equals(existing.getInputFingerprint())) {
                    //命中: 不改状态、不写库、不调模型 -> update_time 保持不变(这就是判据①的落点)
                    log.info("[Fingerprint] 命中 reportId={} 状态={} fp={} 跳过分析", reportId,
                            existing.getStatus(), computedFp);
                    return;
                }
                log.info("[Fingerprint] 未命中 reportId={} 库内={} 本次={}", reportId,
                        existing.getInputFingerprint(), computedFp);
            } catch (Exception e) {
                //指纹是"省一次AI调用"的优化, 不是分析的前置条件 -> 失败就降级, 绝不能用它挡住分析
                log.warn("[Fingerprint] 计算失败, 降级为正常分析 reportId={} {}", reportId, e.toString());
                computedFp = null;
            }
        }

        try {
            log.info("业务处理-分析报告{}", reportId);
            //状态更改为 PROCESSING
            updateStatus(reportId, "PROCESSING");
            //读取文件内容
            String fileContent = readFileContent(fileUrl, fileType);
            log.info("业务处理-提取文件长度{}", fileContent != null ? fileContent.length() : 0);
            //调模型(用同一个 finalPrompt)
            String aiResponse = callAiForAnalysis(reportId, fileContent, finalPrompt);
            AiAnalysisResult aiResult = aiResultParser.parse(aiResponse,reportId);
            if (!aiResult.getWarnings().isEmpty()) {
                log.warn("业务处理-AI解析告警 reportId={} {}", reportId, aiResult.getWarnings());
            }
            int defectCount = analysisResultApplier.apply(reportId, aiResult);
            updateStatus(reportId, "COMPLETED");
            log.info("业务处理-报告分析完毕{} 缺陷数:{}", reportId, defectCount);
            // ===== 先结果、后指纹 =====
            // 状态已由状态机合法落地, 再补指纹; 顺序反了会留下"有指纹 + 非终态"的死局
            persistFingerprint(reportId, sourceFile, finalPrompt, computedFp);
        } catch (Exception e) {
            //兜底一次 FAILED,到那时别让他覆盖原始异常
            try {
                updateStatus(reportId, "FAILED");
            } catch (Exception ignore) {
                log.warn("更新 FAILED 状态也失败了 reportId={}", reportId);
            }
            //堆栈交给外层打(同一个 e), 这里只说清"业务为什么失败"
            log.error("[分析] 失败 reportId={} 已置 FAILED 原因={}", reportId, e.toString());
            if (e instanceof RuntimeException re) {
                throw re;                       //原样抛出: 丢掉类型 = 丢掉重试/死信的正确判断
            }
            throw new RuntimeException("报告分析失败", e);
        }
    }

    //终态集合: 只有"已经分析完"的报告才可能被短路(FAILED/PROCESSING 必须重算)
    private boolean isTerminalStatus(String status) {
        return "COMPLETED".equals(status) || "ROOT_CAUSE_COMPLETED".equals(status);
    }

    /**
     * 写输入指纹: 独立一条 UPDATE, 只碰三列, 绝不碰 status。
     * <p>不复用 updateStatus 的状态机: 状态机管的是"合法流转", 指纹是"可重算的缓存",
     * 两者生命周期不同, 混在一条语句里就得复刻 CAS + 白名单, 必然漂移。</p>
     * <p>失败只降级为"下次重算", 结果仍然正确, 所以这里吞异常不抛。</p>
     */
    private void persistFingerprint(Long reportId, java.nio.file.Path sourceFile,
                                    String finalPrompt, String alreadyComputed) {
        if (sourceFile == null) {
            log.warn("[Fingerprint] 文件不可解析, 不写指纹 reportId={}", reportId);
            return;
        }
        try {
            String modelTag = modelTagSource.tag();
            //短路时已经算过就复用, 避免再读一遍文件(分析期间文件不会变)
            String fp = (alreadyComputed != null)
                    ? alreadyComputed
                    : inputFingerprintService.fingerprint(sourceFile, finalPrompt, modelTag);
            String ver = inputFingerprintService.versionTag(modelTag);
            int rows = qcReportMapper.update(null,
                    new LambdaUpdateWrapper<QcReport>()
                            .set(QcReport::getInputFingerprint, fp)
                            .set(QcReport::getInputFingerprintVer, ver)
                            .set(QcReport::getInputFingerprintAt, LocalDateTime.now())
                            .eq(QcReport::getId, reportId));
            //精准失效这一条详情缓存: 否则 getById 继续返回"指纹为 null"的旧对象(实测踩过)
            var cache = cacheManager.getCache("qcDetail");
            if (cache != null) {
                cache.evict("report:" + reportId);
            }
            log.info("[Fingerprint] 已写入 reportId={} rows={} fp={} ver={}", reportId, rows, fp, ver);
        } catch (Exception e) {
            log.warn("[Fingerprint] 写入失败, 下次会重算 reportId={} {}", reportId, e.toString());
        }
    }

    @Override
    @Cacheable(cacheNames = "qcStats", key = "'trend:' + (#days <= 0 ? 7 : #days)")
    public List<Map<String, Object>> countByTimeTrend(int days) {
        if (days <= 0) {
            days = 7;  // 默认 7 天
        }
        return qcReportMapper.countByTimeTrend(days);
    }

    @Override
    @Cacheable(cacheNames = "qcStats", key = "'line'")
    public List<Map<String, Object>> countByProductionLine() {
        return qcReportMapper.countByProductionLine();
    }

    @Override
    @Cacheable(cacheNames = "qcStats", key = "'batch:' + (#limit <= 0 ? 10 : #limit)")
    public List<Map<String, Object>> countByProductBatch(int limit) {
        if (limit <= 0) {
            limit = 10;  // 默认显示前 10 个批次
        }
        return qcReportMapper.countByProductBatch(limit);
    }

    @Override
    public Map<String, Object> countOverview() {
        Map<String, Object> row = qcReportMapper.countOverview();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", toLong(row, "total"));
        result.put("qualified", toLong(row, "qualified"));
        result.put("pending", toLong(row, "pending"));
        result.put("defects", toLong(row, "defects"));
        return result;
    }

    //SUM() 返回 DECIMAL,这里统一转 long
    private long toLong(Map<String, Object> row, String key) {
        Object value = row == null ? null : row.get(key);
        return value instanceof Number n ? n.longValue() : 0L;
    }

    @Override
    public Map<String, Object> getSavedRootCause(Long reportId) {
        Map<String, Object> response = new HashMap<>();

        QcRootCause saved = qcRootCauseMapper.selectByReportId(reportId);
        if (saved == null){
            response.put("exists", false);
            return response;
        }
        response.put("exists", true);
        response.put("analyzedAt", saved.getAnalyzedAt());
        response.put("analyzedBy", saved.getAnalyzedBy());
        try {
            response.put("result", objectMapper.readValue(saved.getResult(), Map.class));
        } catch (Exception e) {
            // JSON 解析失败时返回原始文本，至少让页面能看到内容
            response.put("result", saved.getResult());
        }
        return response;
    }

    @Override
    public Map<String, Object> analyzeAndSaveRootCause(Long reportId, boolean overwrite, Long operatorId) {
        long start = System.currentTimeMillis();
        QcReport report = qcReportMapper.selectById(reportId);
        if (report == null) {
            throw new BizException(ResultCode.NOT_FOUND, "报告不存在: " + reportId);
        }
        String status = report.getStatus();
        if (!"COMPLETED".equals(status) && !"ROOT_CAUSE_COMPLETED".equals(status)) {
            throw new BizException(ResultCode.CONFLICT,
                    "报告尚未完成原生分析，不能做根因分析（当前状态: " + status + "）");
        }
        //有存档且不是覆盖重跑 -> 直接读档(顺带补同步状态)
        QcRootCause saved = qcRootCauseMapper.selectByReportId(reportId);
        if (saved != null && !overwrite) {
            boolean synced = "COMPLETED".equals(status);
            if (synced && !rootCausePersistenceService.syncStatus(reportId, "ROOT_CAUSE_COMPLETED")) {
                throw new BizException(ResultCode.ERROR, "根因状态同步失败");
            }
            Map<String, Object> response = getSavedRootCause(reportId);
            response.put("synced", synced);
            return response;
        }
        //无存档或覆盖重跑 -> 现场分析
        List<QcDefect> defects = qcDefectService.getByReportId(reportId);
        if (defects == null || defects.isEmpty()) {
            throw new BizException(ResultCode.CONFLICT, "该报告暂无缺陷数据，无法做根因分析");
        }
        QcProductionParam param = qcProductionParamService.getByReportId(reportId);
        if (param == null) {
            throw new BizException(ResultCode.CONFLICT, "该报告暂无生产参数数据，无法做根因分析");
        }
        String aiResponse;
        try {
            String prompt = buildRootCausePrompt(report, defects, param);
            ChatResponse response = chatModelFactory.getChatModel().chat(UserMessage.from(prompt));
            aiResponse = response.aiMessage().text();
        } catch (Exception e) {
            // 对外只给安全文案：e.getMessage() 常带上游/模型/SQL 原文，属于信息泄露
            log.error("[RootCause] AI调用失败 reportId={}", reportId, e);
            throw new BizException(ResultCode.ERROR, "根因分析失败，请稍后重试");
        }
        Map<String, Object> parsed = parseRootCauseResponse(aiResponse);
        String resultJson;
        try {
            resultJson = objectMapper.writeValueAsString(parsed);
        } catch (Exception e) {
            log.error("[RootCause] 结论序列化失败 reportId={}", reportId, e);
            throw new BizException(ResultCode.ERROR, "根因结论序列化失败");
        }
        if (!rootCausePersistenceService.save(reportId, report.getReportNo(), resultJson, operatorId)) {
            throw new BizException(ResultCode.ERROR, "根因结论入档失败");
        }
        //只有 COMPLETED 才需要同步;覆盖重跑时已是 ROOT_CAUSE_COMPLETED,不动状态
        //注意：走到这里结论【已经入档成功】，属于部分成功 —— 报错会让客户端误以为没存
        if ("COMPLETED".equals(status)
                && !rootCausePersistenceService.syncStatus(reportId, "ROOT_CAUSE_COMPLETED")) {
            log.warn("[RootCause] 结论已入档但状态同步失败 reportId={}", reportId);
            parsed.put("warning", "结论已入档，但状态同步失败（下次读取会自动补同步）");
        }
        log.info("[RootCause] 分析完成 reportId={} 耗时{}ms", reportId, System.currentTimeMillis() - start);
        parsed.put("saved", true);
        return parsed;
    }

//    @Override
//    public Map<String, Object> analyzeRootCause(Long reportId) {
//        long start = System.currentTimeMillis();
//        Map<String, Object> result = new java.util.HashMap<>();
//        try {
//            //查询列表
//            QcReport report = qcReportMapper.selectById(reportId);
//            if (report == null) {
//                result.put("error", "报告不存在");
//                return result;
//            }
//            //查询缺陷列表
//            List<QcDefect> defects = qcDefectService.getByReportId(reportId);
//            if (defects == null || defects.isEmpty()) {
//                result.put("error", "该报告暂无缺陷数据");
//                return result;
//            }
//
//
//            //查询生产参数
//            QcProductionParam param = qcProductionParamService.getByReportId(reportId);
//            if (param == null) {
//                result.put("error", "该报告暂无生产参数数据");
//                return result;
//            }
//            //构建根因分析
//            String prompt = buildRootCausePrompt(report, defects, param);
//            dev.langchain4j.data.message.ChatMessage userMessage = dev.langchain4j.data.message.UserMessage.from(prompt);
//            dev.langchain4j.model.chat.response.ChatResponse response = chatModelFactory.getChatModel().chat(userMessage);
//            String aiResponse = response.aiMessage().text();
//            log.debug("根因分析AI 返回长度" + (aiResponse != null ? aiResponse.length() : 0));
//            //解析
//            result = parseRootCauseResponse(aiResponse);
//            //附加原始数据
//            result.put("defectCount", defects.size());
//            result.put("severityLevel", report.getSeverityLevel());
//        } catch (Exception e) {
//            log.error("根因分析 失败" + e.getMessage(), e);
//            result.put("error", "根因分析失败：" + e.getMessage());
//        }
//        log.info("[L0] 根因分析完成，耗时 {} ms", System.currentTimeMillis() - start);
//        return result;
//    }

    //分析prompt
    private String buildRootCausePrompt(QcReport report, List<QcDefect> defects, QcProductionParam param) {
        StringBuilder sb = new StringBuilder();

        sb.append("你是一个专业的质量检测分析师，请根据以下信息进行根因分析。\n\n");

        // 报告信息
        sb.append("【报告信息】\n");
        sb.append("产品名称：").append(report.getProductName()).append("\n");
        sb.append("产品批次：").append(report.getProductBatch()).append("\n");
        sb.append("生产线：").append(report.getProductionLine()).append("\n");
        sb.append("检验员：").append(report.getInspector()).append("\n\n");

        // 缺陷信息
        sb.append("【缺陷信息】共 ").append(defects.size()).append(" 个缺陷\n");
        for (int i = 0; i < defects.size(); i++) {
            QcDefect d = defects.get(i);
            sb.append(i + 1).append(". 类型：").append(d.getDefectType())
                    .append("，位置：").append(d.getDefectPosition())
                    .append("，严重程度：").append(d.getSeverity())
                    .append("，描述：").append(d.getDescription()).append("\n");
        }
        sb.append("\n");

        // 生产参数
        sb.append("【生产参数】\n");
        sb.append("温度：").append(param.getTemperature()).append("°C\n");
        sb.append("压力：").append(param.getPressure()).append("MPa\n");
        sb.append("湿度：").append(param.getHumidity()).append("%\n");
        sb.append("速度：").append(param.getSpeed()).append("rpm\n");
        sb.append("操作员：").append(param.getOperator()).append("\n");
        if (param.getRemark() != null && !param.getRemark().isEmpty()) {
            sb.append("备注：").append(param.getRemark()).append("\n");
        }
        sb.append("\n");

        // 任务要求
        sb.append("【任务要求】\n");
        sb.append("请分析每个缺陷可能的根本原因，特别是与生产参数的关联性。\n");
        sb.append("请给出具体的参数调整建议。\n\n");

        sb.append("【输出格式】\n");
        sb.append("请严格按以下 JSON 格式输出，不要添加其他文字：\n");
        sb.append("{\n");
        sb.append("  \"rootCauses\": [\n");
        sb.append("    {\n");
        sb.append("      \"defectType\": \"缺陷类型\",\n");
        sb.append("      \"possibleCause\": \"可能原因\",\n");
        sb.append("      \"relatedParam\": \"相关参数(temperature/pressure/humidity/speed)\",\n");
        sb.append("      \"currentValue\": \"当前值\",\n");
        sb.append("      \"suggestedValue\": \"建议值\",\n");
        sb.append("      \"confidence\": 85.0,\n");
        sb.append("      \"recommendation\": \"具体建议\"\n");
        sb.append("    }\n");
        sb.append("  ],\n");
        sb.append("  \"summary\": \"总体分析结论\"\n");
        sb.append("}");

        return sb.toString();
    }

    //ai根因分析
    private Map<String, Object> parseRootCauseResponse(String aiResponse) {
        Map<String, Object> result = new java.util.HashMap<>();

        try {
            // 清理 markdown 标记
            String cleaned = cleanJsonResponse(aiResponse);

            com.fasterxml.jackson.databind.JsonNode root =
                    new com.fasterxml.jackson.databind.ObjectMapper().readTree(cleaned);

            // 提取 summary
            String summary = getTextOrDefault(root, "summary", "无分析结论");
            result.put("summary", summary);

            // 提取 rootCauses 数组
            com.fasterxml.jackson.databind.JsonNode causesNode = root.get("rootCauses");
            if (causesNode == null || !causesNode.isArray()) {
                result.put("rootCauses", new java.util.ArrayList<>());
                return result;
            }

            List<Map<String, Object>> rootCauses = new java.util.ArrayList<>();
            for (com.fasterxml.jackson.databind.JsonNode causeNode : causesNode) {
                Map<String, Object> cause = new java.util.HashMap<>();
                cause.put("defectType", getTextOrDefault(causeNode, "defectType", "未知"));
                cause.put("possibleCause", getTextOrDefault(causeNode, "possibleCause", "未知"));
                cause.put("relatedParam", getTextOrDefault(causeNode, "relatedParam", "未知"));
                cause.put("currentValue", getTextOrDefault(causeNode, "currentValue", "未知"));
                cause.put("suggestedValue", getTextOrDefault(causeNode, "suggestedValue", "未知"));
                cause.put("confidence", causeNode.has("confidence") ?
                        causeNode.get("confidence").asDouble() : 80.0);
                cause.put("recommendation", getTextOrDefault(causeNode, "recommendation", "无建议"));
                rootCauses.add(cause);
            }

            result.put("rootCauses", rootCauses);

        } catch (Exception e) {
            // rawResponse 改只进日志：它包含 prompt 带出的缺陷明细与生产参数原文，
            // 回给客户端等于把内部数据整体外泄
            log.error("[RootCause] AI 响应解析失败", e);
            log.debug("[RootCause] 原始响应: {}", aiResponse);
            throw new BizException(ResultCode.ERROR, "AI 返回内容无法解析，请重试");
        }

        return result;
    }

    @Cacheable(cacheNames = "qcDetail", key = "'reportNo:' + #reportNo", unless = "#result == null")
    @Override
    public QcReport getByReportNo(String reportNo) {
        if (!StringUtils.hasText(reportNo)) {
            return null;
        }
        return qcReportMapper.selectByReportNo(reportNo.trim());
    }

    @Override
    public QcReport getArchivedByReportNo(String reportNo){
        if(!StringUtils.hasText(reportNo))return null;
        //编号粘贴容易带有空格,加个trim()
        return qcReportMapper.selectArchivedByReportNo(reportNo.trim());
    }
}
