package org.mate.mate10.controller;

import lombok.extern.slf4j.Slf4j;
import org.mate.mate10.dto.eval.EvalReport;
import org.mate.mate10.dto.eval.EvalTask;
import org.mate.mate10.dto.rag.NamedText;
import org.mate.mate10.service.EvalTaskService;
import org.mate.mate10.service.FileParseService;
import org.springframework.core.io.Resource;
import org.mate.mate10.common.BizException;
import org.mate.mate10.common.Result;
import org.mate.mate10.common.ResultCode;
import org.mate.mate10.service.RagService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

@Slf4j
@RestController
@RequestMapping("/rag")
public class RagController {

    @Autowired
    private RagService ragService;
    @Autowired
    private FileParseService fileParseService;
    @Autowired
    private EvalTaskService evalTaskService;

    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/add-text")
    public Result<Void> addText(@RequestBody String text) {
        ragService.addText(text);
        return Result.success();
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/upload")
    public Result<Void> uploadFile(@RequestParam("file") MultipartFile file) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new BizException(ResultCode.BAD_REQUEST, "文件不能为空");
        }
        String original = file.getOriginalFilename();
        String suffix = (original != null && original.contains("."))
                ? original.substring(original.lastIndexOf('.')).toLowerCase()
                : "";

        String text;
        if (".txt".equals(suffix) || ".md".equals(suffix)) {
            text = new String(file.getBytes(), StandardCharsets.UTF_8);
        } else {
            String fileType = switch (suffix) {
                case ".pdf" -> "PDF";
                case ".doc", ".docx" -> "WORD";
                case ".xls", ".xlsx" -> "EXCEL";
                case ".jpg", ".jpeg", ".png", ".gif", ".bmp" -> "IMAGE";
                default -> null;
            };
            if (fileType == null) {
                throw new BizException(ResultCode.BAD_REQUEST,
                        "不支持的文件类型，仅支持 txt/md/pdf/doc/docx/xls/xlsx/图片");
            }
            //临时文件必须保留原后缀: FileParseService 内部靠 .docx 判断走 XWPF 还是 HWPF, 统一改成 .txt 会走错分支
            Path tempFile = Files.createTempFile("rag-", suffix);
            try {
                try (InputStream in = file.getInputStream()) {
                    Files.copy(in, tempFile, StandardCopyOption.REPLACE_EXISTING);
                }
                text = fileParseService.parseFileContent(tempFile.toString(), fileType);
            } finally {
                Files.deleteIfExists(tempFile);
            }
        }

        if (text == null || text.isBlank()) {
            throw new BizException(ResultCode.BAD_REQUEST,
                    "未能从文件中提取到文字（扫描件请确认 Tesseract 已配置，或文件本身为空）");
        }
        //把原始文件名带进元数据：不传的话 Q1 之后检索仍然标不出来源（这是"依据哪份文件"的唯一来源）
        String source = (original == null || original.isBlank()) ? "上传文件" : original;
        ragService.addText(text, source, RagService.ORIGIN_UPLOAD);
        log.info("[RAG] 知识文件入库: {} ({}), 正文 {} 字", original, suffix, text.length());
        return Result.success();
    }

    @PostMapping("/ask")
    public Result<String> ask(@RequestBody String question) {
        String answer = ragService.ask(question);
        return Result.success(answer);
    }

    @PreAuthorize("hasRole('ADMIN')")
    @DeleteMapping("/clear")
    public Result<Void> clear() {
        ragService.clearKnowledgeBase();
        return Result.success();
    }
    //预设上下文
    @PostMapping("/qc-ask")
    public Result<String> qcAsk(@RequestBody String question) {
        return Result.success(ragService.qcAsk(question));
    }
    //预设质检标准知识库
//    @PostMapping("/init-qc-knowledge")
//    public Result<Void> initQcKnowledge() {
//        String qcStandards = """
//        【质量检测标准】
//
//        1. 外观检测标准：
//           - 划痕：深度不超过 0.1mm，长度不超过 5mm 为合格
//           - 裂纹：任何可见裂纹均为不合格
//           - 色差：ΔE 值小于 2.0 为合格
//           - 变形：扭曲度不超过 0.5mm 为合格
//
//        2. 尺寸检测标准：
//           - 长度公差：±0.05mm
//           - 宽度公差：±0.03mm
//           - 高度公差：±0.02mm
//
//        3. 重量检测标准：
//           - 单件重量公差：±5%
//
//        4. 常见缺陷处理建议：
//           - 划痕：建议抛光处理
//           - 裂纹：建议报废或焊接修复
//           - 色差：建议重新喷涂
//           - 变形：建议校正或更换
//        """;
//        ragService.addText(qcStandards);
//        return Result.success();
//    }
    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/init-qc-knowledge")
    public Result<Integer> initQcKnowledge() throws IOException {

        Resource[] resources = new PathMatchingResourcePatternResolver()
                .getResources("classpath:knowledge/*.md");

        // 读文件留在 Controller（Service 不依赖 Spring 的 Resource）。
        // 读失败发生在这里，此刻旧知识一个块都没动 —— 清空在 Service 里更靠后。
        List<NamedText> docs = new ArrayList<>();
        for (Resource r : resources) {
            try (InputStream in = r.getInputStream()) {
                String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                docs.add(new NamedText(r.getFilename(), text));
            }
        }

        int count = ragService.replaceBuiltinKnowledge(docs);
        log.info("[RAG] 重新装载内置知识 {} 篇（上传的知识未改动）", count);
        return Result.success(count);
    }

    // 与 /eval/async 共用同一把锁：任一在跑，另一入口立刻 409，不排队
    @GetMapping("/eval")
    @PreAuthorize("hasRole('ADMIN')")
    public Result<EvalReport> eval() {
        try {
            return Result.success(evalTaskService.runSync());
        } catch (IllegalStateException e) {
            throw new BizException(ResultCode.CONFLICT, e.getMessage());
        } catch (Exception e) {
            throw new BizException(ResultCode.ERROR, "评测失败", e);
        }
    }

    //异步提交测评 立即返回taskId, 前端轮询 /eval/task/{taskId} 取进度和结果
    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/eval/async")
    public Result<EvalTask> evalAsync() {
        try {
            return Result.success(evalTaskService.submit());
        } catch (IllegalStateException e) {
            throw new BizException(ResultCode.CONFLICT, e.getMessage());
        } catch (Exception e) {
            throw new BizException(ResultCode.ERROR, "提交评测任务失败", e);
        }
    }

    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/eval/task/{taskId}")
    public Result<EvalTask> evalTask(@PathVariable String taskId) {
        EvalTask t = evalTaskService.get(taskId);
        if (t == null) {
            throw new BizException(ResultCode.NOT_FOUND, "任务不存在或已过期: " + taskId);
        }
        return Result.success(t);
    }


}