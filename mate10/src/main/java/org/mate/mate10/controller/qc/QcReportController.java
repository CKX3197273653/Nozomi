package org.mate.mate10.controller.qc;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.extern.slf4j.Slf4j;
import org.mate.mate10.common.AttachmentResolver;
import org.mate.mate10.common.BizException;
import org.mate.mate10.common.ResultCode;
import org.mate.mate10.common.qc.QcSeverityChangeType;
import org.mate.mate10.entity.qc.QcDefect;
import org.mate.mate10.entity.qc.QcProductionParam;
import org.mate.mate10.service.Impl.qc.QcReportPdfService;
import org.mate.mate10.service.qc.*;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.mate.mate10.common.Result;
import org.mate.mate10.common.qc.QcReportFieldExtractor;
import org.mate.mate10.dto.ManualReportRequest;
import org.mate.mate10.dto.ReportAuditDTO;
import org.mate.mate10.entity.qc.QcReport;
import org.mate.mate10.service.FileParseService;
import org.mate.mate10.service.ReportAuditService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/api/qc/report")
public class QcReportController {
    @Autowired
    private QcReportService qcReportService;
    @Autowired
    private ReportAuditService reportAuditService;
    @Autowired
    private org.mate.mate10.common.CurrentUserProvider currentUser;
    @Autowired
    private QcSeverityGradingService severityGradingService;
    @Autowired
    private QcSeverityBackfillService backfillService;
    @Autowired
    private FileParseService fileParseService;
    @Autowired
    private QcManualReportService manualReportService;
    @Autowired
    private QcDefectService qcDefectService;
    @Autowired
    private QcProductionParamService qcProductionParamService;
    @Autowired
    private QcReportPdfService qcReportPdfService;

    private static final long MAX_FILE_SIZE = 20L * 1024 * 1024;

    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/{reportNo}/audit")
    public Result<ReportAuditDTO> audit(@PathVariable String reportNo) {
        if (reportNo == null || reportNo.isBlank()) {
            throw new BizException(ResultCode.BAD_REQUEST,"reportNo 不能为空");
        }
        return Result.success(reportAuditService.audit(reportNo));
    }

    //创建报告
    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/create")
    public Result<Long> createReport(@RequestBody QcReport report) {
        //校验
        if (report.getReportNo() == null || report.getReportNo().isEmpty()) {
            throw new BizException(ResultCode.BAD_REQUEST, "编号不能空");
        }
        if (report.getProductName() == null || report.getProductName().isEmpty()) {
            throw new BizException(ResultCode.BAD_REQUEST, "产品名称不能空");
        }
        //初始状态由 Service 强制 PENDING,客户端传什么都不算
        if (report.getInspectTime() == null){
            report.setInspectTime(LocalDateTime.now());
        }

        Long reportId = qcReportService.createReport(report);
        return Result.success(reportId);
    }

    //分页查询
    @GetMapping("/page")
    public Result<Page<QcReport>> pageList(
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "10") int pageSize,
            @RequestParam(required = false) String reportNo,
            @RequestParam(required = false) String productName,
            @RequestParam(required = false) String productBatch,
            @RequestParam(required = false) String productionLine,
            @RequestParam(required = false) String status) {
        Page<QcReport> page = qcReportService.pageList(pageNum, pageSize,
                reportNo, productName, productBatch, productionLine, status);
        page.getRecords().forEach(this::fillFileExists);
        return Result.success(page);
    }

    //归档列表(ADMIN):@TableLogic 会把归档行挡在 Wrapper 之外,所以专门走手写 SQL
    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/archived/page")
    public Result<Page<QcReport>> archivedPage(
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "10") int pageSize,
            @RequestParam(required = false) String reportNo,
            @RequestParam(required = false) String productName) {
        return Result.success(qcReportService.pageArchived(pageNum, pageSize, reportNo, productName));
    }

    //归档单详情(ADMIN):带归档人用户名,供"查看"弹窗;只读,不触发任何 AI
    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/archived/{id}")
    public Result<QcReport> archivedDetail(@PathVariable Long id) {
        QcReport report = qcReportService.getArchivedById(id);
        if (report == null) {
            throw new BizException(ResultCode.NOT_FOUND, "归档报告不存在: " + id);
        }
        fillFileExists(report);
        return Result.success(report);
    }

    //查询详细报告
    @GetMapping("/{id}")
    public Result<QcReport> getById(@PathVariable Long id) {
        QcReport report = qcReportService.getById(id);
        if (report != null) {
            fillFileExists(report);
            return Result.success(report);
        }
        throw new BizException(ResultCode.NOT_FOUND, "报告不存在");
    }

    //文件上传
    @PostMapping("/upload")
    public Result<Long> uploadReport(
            @RequestParam("file") MultipartFile file,
            @RequestParam String reportNo,
            @RequestParam String productName,
            @RequestParam String productBatch,
            @RequestParam String productionLine,
            @RequestParam String inspector,
            @RequestParam(value = "prompt",required = false) String prompt){
        try{

            //校验
            //空文件
            if (file.isEmpty()){
                throw new BizException(ResultCode.BAD_REQUEST, "文件不能空");
            }
            //大小
            if (file.getSize() > MAX_FILE_SIZE) {
                throw new BizException(ResultCode.BAD_REQUEST,
                        "文件超过 " + (MAX_FILE_SIZE / 1024 / 1024) + "MB，请压缩后重试");
            }
            //获取文件名称和判断类型
            String originalFilename = file.getOriginalFilename();
            String fileType = getFileType(originalFilename);
            if (fileType == null) {
                throw new BizException(ResultCode.BAD_REQUEST, "不支持的文件类型，仅支持 PDF、图片、Word、Excel");
            }
            if (!magicMatches(file, fileType)) {
                throw new BizException(ResultCode.BAD_REQUEST,
                        "文件内容与扩展名不符（可能被改过后缀），请上传真实文件");
            }

            //保存到本地
            String fileUrl = saveFile(file);
            //创建报告记录
            QcReport report = new QcReport();
            report.setReportNo(reportNo);
            report.setProductName(productName);
            report.setProductBatch(productBatch);
            report.setProductionLine(productionLine);
            report.setInspector(inspector);
            report.setFileUrl(fileUrl);
            report.setFileType(fileType);
            report.setStatus("PENDING");
            report.setInspectTime(LocalDateTime.now());
            //调用Service保存, 落库失败回滚到刚保存的附件, 文件系统不在事务中, 只能补偿
            Long reportId ;
            try{
                reportId = qcReportService.createReport(report);
            }catch(RuntimeException e){
                deleteUploadedFile(fileUrl);
                throw e;
            }
            //首次分析: 新报告库里没有指纹, 不会短路(force=false 保持语义清晰)
            qcReportService.sendAnalyzeTask(reportId, report.getFileUrl(), report.getFileType(), prompt, false);
            return Result.success(reportId);
        } catch (IOException e) {
            throw new BizException(ResultCode.ERROR, "文件上传失败", e);
        }
    }

    /**
     * 重发分析任务 —— 救活"卡住"的报告。
     *
     * <p>【为什么需要它】sendAnalyzeTask 原来只有 uploadReport 一个调用点：
     * 报告上传后若分析失败（进 DLT 或异常中断），状态永久停在 PENDING，
     * 界面没有任何重试入口，只能重新上传一份新文件。
     *
     * <p>【为什么不用 DLT 重投代替】重投只能救"消息还在死信里"的情况，
     * 而且同一原因（报告不存在/文件丢失）重投一百次还是失败；
     * 这个接口不依赖死信是否存在，覆盖面更大。
     */
    @PostMapping("/{id}/reanalyze")
    public Result<Void> reanalyze(@PathVariable Long id) {
        //getById 带 @TableLogic 过滤 -> 已归档的报告查不到，正好符合"归档的不再分析"
        QcReport report = qcReportService.getById(id);
        if (report == null) {
            throw new BizException(ResultCode.NOT_FOUND, "报告不存在或已归档: " + id);
        }
        //手工录入的报告没有原始文件，重发也只会失败 -> 提前拦掉，别浪费一次重试
        if (report.getFileUrl() == null || report.getFileUrl().isBlank()) {
            throw new BizException(ResultCode.BAD_REQUEST, "该报告没有原始文件，无法重新分析");
        }
        //分析中的不重发，避免同一报告被并发分析两遍
        if ("PROCESSING".equals(report.getStatus())) {
            throw new BizException(ResultCode.CONFLICT, "该报告正在分析中，请稍后");
        }
        //force=true: 用户点了"重新分析"就要真的重算, 不能被输入指纹短路挡回来
        qcReportService.sendAnalyzeTask(id, report.getFileUrl(), report.getFileType(), null, true);
        log.info("[Reanalyze] 已重发分析任务 reportId={} 原状态={} force=true", id, report.getStatus());
        return Result.success();
    }

    //从文件识别头部字段: 同步解析、只读不写(临时文件用完即删)
    @PostMapping("/parse-preview")
    public Result<Map<String, Object>> parsePreview(@RequestParam("file") MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BizException(ResultCode.BAD_REQUEST, "文件不能空");
        }
        if (file.getSize() > MAX_FILE_SIZE) {
            throw new BizException(ResultCode.BAD_REQUEST,
                    "文件超过 " + (MAX_FILE_SIZE / 1024 / 1024) + "MB，请压缩后重试");
        }
        String fileType = getFileType(file.getOriginalFilename());
        if (fileType == null) {
            throw new BizException(ResultCode.BAD_REQUEST, "不支持的文件类型，仅支持 PDF、图片、Word、Excel");
        }
        if (!magicMatches(file, fileType)) {
            throw new BizException(ResultCode.BAD_REQUEST,
                    "文件内容与扩展名不符（可能被改过后缀），请上传真实文件");
        }

        String fileUrl;
        try {
            fileUrl = saveFile(file);
        } catch (IOException e) {
            throw new BizException(ResultCode.ERROR, "文件读取失败", e);
        }

        String text;
        try {
            java.nio.file.Path path = AttachmentResolver.resolve(fileUrl);
            text = fileParseService.parseFileContent(path == null ? fileUrl : path.toString(), fileType);
        } catch (Exception e) {
            //解析失败不阻断用户: 回填是锦上添花, 手填永远可用
            log.warn("[Preview] 解析失败 fileType={} : {}", fileType, e.getMessage());
            text = null;
        } finally {
            discardFile(fileUrl);
        }

        QcReportFieldExtractor.Extracted extracted = QcReportFieldExtractor.extract(text);
        Map<String, Object> data = new java.util.LinkedHashMap<>();
        data.put("fileType", fileType);
        data.put("fields", extracted.recognized());
        data.put("missing", extracted.missing());
        data.put("textLength", text == null ? 0 : text.length());
        data.put("textPreview", preview(text, 200));

        // 编号冲突预检: uk_report_no 不含 deleted 过滤 -> 归档行也占着编号
        // (@TableLogic 会把 selectByReportNo 的归档行滤掉, 所以必须再查一次 selectArchivedByReportNo)
        String recognizedNo = extracted.reportNo();
        boolean reportNoExists = false;
        if (recognizedNo != null) {
            reportNoExists = qcReportService.getByReportNo(recognizedNo) != null
                    || qcReportService.getArchivedByReportNo(recognizedNo) != null;
        }
        data.put("reportNoExists", reportNoExists);
        log.info("[Preview] 文件类型={} 正文={}字 识别={}项 未识别={} 编号={} 已存在={}",
                fileType, data.get("textLength"), extracted.recognized().size(), extracted.missing(),
                recognizedNo, reportNoExists);
        return Result.success(data);
    }

    //手工填表建单: 无源文件, 创建即 COMPLETED（不走状态机, 因为创建不是流转）
    @PostMapping("/manual")
    public Result<QcManualReportService.SubmitResult> submitManual(@RequestBody ManualReportRequest request) {
        Long uid = currentUser.userIdOrNull();
        String operator = uid == null ? "SYSTEM" : "uid:" + uid;
        QcManualReportService.SubmitResult result = manualReportService.submit(request, operator);
        return Result.success(result);
    }

        //更新报告
    @PreAuthorize("hasRole('ADMIN')")
    @PutMapping("/{id}/status")
    public Result<Void> updateStatus(@PathVariable Long id,
    @RequestParam String status) {
        boolean success = qcReportService.updateStatus(id, status);
        if (!success) {
            throw new BizException(ResultCode.NOT_FOUND, "更新状态失败，报告可能不存在");
        }
        return Result.success();
    }
    //删除报告
    @PreAuthorize("hasRole('ADMIN')")
    @DeleteMapping("/{id}")
    public Result<Void> deleteReport(@PathVariable Long id) {
        Long operatorId = currentUser.userIdOrNull();
        boolean success = qcReportService.deleteReport(id,operatorId);
            if (!success) {
                throw new BizException(ResultCode.NOT_FOUND, "删除失败，报告可能不存在");
            }
        return Result.success();
    }

    //取消归档
    @PreAuthorize("hasRole('ADMIN')")
    @PutMapping("/{id}/unarchive")
    public Result<Void> unarchiveReport(@PathVariable Long id) {
        Long operatorId = currentUser.userIdOrNull();
        boolean success = qcReportService.unarchiveReport(id,operatorId);
        if (!success){
            throw new BizException(ResultCode.NOT_FOUND,"取消归档失败,报告不存在或未归档");
        }
        return  Result.success();
    }

    @PreAuthorize("hasRole('ADMIN')")
    @DeleteMapping("/{id}/purge")
    public Result<Void> purgeReport(@PathVariable Long id) {
        boolean ok = qcReportService.purgeReport(id);
        if (!ok) {
            throw new BizException(ResultCode.NOT_FOUND, "彻底删除失败，报告不存在");
        }
        return Result.success();
    }

    //私有方法
    //根据文件名称判断类型
    private static final Map<String, String> FILE_TYPE_MAP;

    // 静态代码块初始化 Map
    static {
        Map<String, String> map = new java.util.HashMap<>();
        // PDF
        map.put(".pdf", "PDF");
        // 图片
        map.put(".jpg", "IMAGE");
        map.put(".jpeg", "IMAGE");
        map.put(".png", "IMAGE");
        map.put(".gif", "IMAGE");
        map.put(".bmp", "IMAGE");
        // Word 文档
        map.put(".doc", "WORD");
        map.put(".docx", "WORD");
        // Excel 表格
        map.put(".xls", "EXCEL");
        map.put(".xlsx", "EXCEL");
        // 赋值给常量
        FILE_TYPE_MAP = java.util.Collections.unmodifiableMap(map);
    }
    private String getFileType(String filename) {
        if (filename == null || !filename.contains(".")) {
            return null;
        }
        String suffix = filename.substring(filename.lastIndexOf(".")).toLowerCase();
        return FILE_TYPE_MAP.get(suffix);
    }
        //保存到本地
        private String saveFile(MultipartFile file) throws IOException {
            // 获取原始文件名
            String originalFilename = file.getOriginalFilename();
            // 获取文件后缀
            String suffix = originalFilename.substring(originalFilename.lastIndexOf("."));
            // 生成唯一文件名（时间戳+后缀）
            String newFilename = System.currentTimeMillis() + suffix;
            // 创建保存目录
            String uploadDir = "uploads/qc/";
            java.io.File dir = new java.io.File(uploadDir);
            if (!dir.exists()) {
                dir.mkdirs();}
            // 写入文件
            Path path = Paths.get(uploadDir + newFilename);
            try (java.io.InputStream in = file.getInputStream()) {
                Files.copy(in, path, StandardCopyOption.REPLACE_EXISTING);
            }
            // 返回文件路径
            return uploadDir + newFilename;
    }
    private void deleteUploadedFile(String fileUrl) {
        if (fileUrl == null || fileUrl.isBlank()) return;
        java.nio.file.Path f = AttachmentResolver.resolve(fileUrl);
        if (f == null) {
            log.warn("[Upload] 附件解析不到实体文件(旧格式 /files/x 已按 uploads/qc/x 探测过，仍不存在), 跳过清理: {}", fileUrl);
            return;
        }
        try{
            boolean deleted = java.nio.file.Files.deleteIfExists(f);
            log.warn("[Upload] 落库失败, 已回滚附件 {} -> {}",f,deleted ? "已删除" : "文件不存在");
        }catch (Exception e){
            log.warn("[Upload] 回滚附件失败: {} , {}",fileUrl,e.getMessage());
        }
    }

    //预演用的临时文件: 删就删了, 不能说成"落库失败回滚"(日志会误导排查)
    private void discardFile(String fileUrl) {
        if (fileUrl == null || fileUrl.isBlank()) return;
        java.nio.file.Path f = AttachmentResolver.resolve(fileUrl);
        if (f == null) return;
        try {
            java.nio.file.Files.deleteIfExists(f);
            log.debug("[Preview] 临时文件已清理: {}", fileUrl);
        } catch (Exception e) {
            log.warn("[Preview] 临时文件清理失败: {} ({})", fileUrl, e.getMessage());
        }
    }

    //正文预览: 压成单行, 只留前 max 字 —— 便于回答"为什么没识别到"
    private String preview(String text, int max) {
        if (text == null || text.isBlank()) return "";
        String head = text.substring(0, Math.min(text.length(), 2000));
        String flat = head.replaceAll("\\s+", " ").trim();
        return flat.length() <= max ? flat : flat.substring(0, max) + "…";
    }

    private boolean magicMatches(MultipartFile file, String fileType) {
        byte[] head;
        try (java.io.InputStream in = file.getInputStream()) {
            head = in.readNBytes(8);
        } catch (IOException e) {
            log.warn("[Upload] 读取文件头失败: {}", e.getMessage());
            return false;
        }
        if (head.length < 4) {
            return false;
        }
        return switch (fileType) {
            case "PDF" -> head[0] == 0x25 && head[1] == 0x50 && head[2] == 0x44 && head[3] == 0x46;
            case "WORD", "EXCEL" -> isZip(head) || isOle(head);
            case "IMAGE" -> isPng(head) || isJpeg(head) || isGif(head) || isBmp(head);
            default -> false;
        };
    }
    private boolean isPng(byte[] h) {
        return (h[0] & 0xFF) == 0x89 && h[1] == 0x50 && h[2] == 0x4E && h[3] == 0x47;
    }
    private boolean isJpeg(byte[] h) {
        return (h[0] & 0xFF) == 0xFF && (h[1] & 0xFF) == 0xD8 && (h[2] & 0xFF) == 0xFF;
    }
    private boolean isGif(byte[] h) {
        return h[0] == 0x47 && h[1] == 0x49 && h[2] == 0x46 && h[3] == 0x38;
    }
    private boolean isBmp(byte[] h) {
        return h[0] == 0x42 && h[1] == 0x4D;
    }
    // .docx/.xlsx 或 .doc/.xls
    private boolean isZip(byte[] h) {
        return h[0] == 0x50 && h[1] == 0x4B
                && (h[2] == 0x03 || h[2] == 0x05 || h[2] == 0x07)
                && (h[3] == 0x04 || h[3] == 0x06 || h[3] == 0x08);
    }
    //老版 .doc / .xls 是 OLE 复合文档: D0 CF 11 E0
    private boolean isOle(byte[] h) {
        return (h[0] & 0xFF) == 0xD0 && (h[1] & 0xFF) == 0xCF
                && h[2] == 0x11 && (h[3] & 0xFF) == 0xE0;
    }

    private void fillFileExists(QcReport report) {
        if (report == null)return;;
        report.setFileExists(attachmentExists(report.getFileUrl()));
    }
    private boolean attachmentExists(String fileUrl) {
        return AttachmentResolver.resolve(fileUrl) != null;
    }

    @GetMapping("/stats/overview")
    public Result<Map<String, Object>> statsOverview() {
        return Result.success(qcReportService.countOverview());
    }

    @GetMapping("/stats/trend")
    public Result<List<Map<String, Object>>> statsByTrend(
            @RequestParam(value = "days", defaultValue = "7") int days) {
        List<Map<String, Object>> result = qcReportService.countByTimeTrend(days);
        return Result.success(result);
    }
    @GetMapping("/stats/production-line")
    public Result<List<Map<String, Object>>> statsByProductionLine() {
        List<Map<String, Object>> result = qcReportService.countByProductionLine();
        return Result.success(result);
    }
    @GetMapping("/stats/product-batch")
    public Result<List<Map<String, Object>>> statsByProductBatch(
            @RequestParam(value = "limit", defaultValue = "10") int limit) {
        List<Map<String, Object>> result = qcReportService.countByProductBatch(limit);
        return Result.success(result);
    }
    //根因结论读取(读档案,不触发AI)
    @GetMapping("/{id}/root-cause")
    public Result<Map<String, Object>> getRootCause(@PathVariable Long id) {
        return Result.success(qcReportService.getSavedRootCause(id));
    }

    //根因分析触发(无档案->分析并入档; overwrite=true->覆盖重跑)
    @PostMapping("/{id}/root-cause")
    public Result<Map<String, Object>> analyzeRootCause(@PathVariable Long id,
                                                        @RequestParam(defaultValue = "false") boolean overwrite) {
        Long operatorId = currentUser.userIdOrNull();
        // 失败原因已由 service 按性质抛对应状态码（404 不存在 / 409 状态不对 / 500 内部错误），
        // 这里不再 containsKey("error") 一刀切 500
        return Result.success(qcReportService.analyzeAndSaveRootCause(id, overwrite, operatorId));
    }

    //重算单份报告的机器等级 (规则调整后 / 修复脏数据时调用)   用POST 写库并追查审计行,不是幂等查询
    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/{id}/recalculate-severity")
    public Result<QcSeverityGradingService.RecalcResult> recalculateSeverity(@PathVariable Long id) {
        Long uid = currentUser.userIdOrNull();
        String operator = uid == null ? "SYSTEM" : "uid:" + uid;

        QcSeverityGradingService.RecalcResult result =
                severityGradingService.recompute(id, operator, QcSeverityChangeType.RECALC);
        if (result == null) {
            throw new BizException(ResultCode.NOT_FOUND, "报告不存在或已归档: " + id);
        }
        return Result.success(result);
    }

    //全量回填:dryRun=true 只算不写(先看清单),false 才落库   影响所有报告,限 ADMIN
    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/recalculate-severity")
    public Result<QcSeverityBackfillService.RecalcAllResult> recalculateAllSeverity(
            @RequestParam(defaultValue = "true") boolean dryRun) {
        Long uid = currentUser.userIdOrNull();
        String operator = uid == null ? "SYSTEM" : "uid:" + uid;

        QcSeverityBackfillService.RecalcAllResult result = backfillService.recomputeAll(operator, dryRun);
        return Result.success(result);
    }

    //导出 PDF(统一模板):用业务编号定位,在用报告=所有登录用户;归档报告=仅 ADMIN(非 ADMIN 一律 404)
    @GetMapping("/{reportNo}/pdf")
    public ResponseEntity<byte[]> exportPdf(@PathVariable String reportNo) {
        if (reportNo == null || reportNo.isBlank()) {
            throw new BizException(ResultCode.BAD_REQUEST, "reportNo 不能为空");
        }
        QcReport report = qcReportService.getByReportNo(reportNo);
        boolean archived = false;
        if (report == null) {
            //@TableLogic 把归档行挡在 getByReportNo 之外,这里单独捞一次
            report = qcReportService.getArchivedByReportNo(reportNo);
            archived = true;
            if (report != null && !currentUser.isAdmin()) {
                //403 等于告诉对方"这份存在但你没权限",所以对外统一说"不存在"
                throw new BizException(ResultCode.NOT_FOUND, "报告不存在: " + reportNo);
            }
        }
        if (report == null) {
            throw new BizException(ResultCode.NOT_FOUND, "报告不存在: " + reportNo);
        }

        Long id = report.getId();
        List<QcDefect> defects = qcDefectService.getByReportId(id);
        QcProductionParam param = qcProductionParamService.getByReportId(id);
        byte[] pdf = qcReportPdfService.render(report, defects, param);

        String name = reportNo.replaceAll("[\\r\\n\"\\\\]", "") + ".pdf";
        String encoded = URLEncoder.encode(name, StandardCharsets.UTF_8).replace("+", "%20");
        log.info("[PDF] 导出 reportNo={} id={} archived={} bytes={}",
                reportNo, id, archived, pdf.length);

        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + encoded)
                .cacheControl(CacheControl.noStore())
                .body(pdf);
    }
}
