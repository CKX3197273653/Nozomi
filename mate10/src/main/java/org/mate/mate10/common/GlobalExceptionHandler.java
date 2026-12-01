package org.mate.mate10.common;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.Map;
import java.util.stream.Collectors;

/**
 * 全局异常出口。
 *
 * 这里刻意返回 ResponseEntity 而不是裸 Result：
 * 只返回 Result 时 Spring 一律写 HTTP 200，把错误语义全部塞进 body.code，
 * 于是网关/浏览器/axios/监控都看不出这是一次失败请求（Nginx 记 200、Prometheus 记 2xx、
 * 前端 axios 走 then 分支）。现在让 HTTP 状态码与 body.code 一致。
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @Value("${app.error.detail:false}")
    private boolean errorDetail;

    /** 统一出口：HTTP 状态码与 body.code 恒等，避免两处各写一遍、日后漂移。 */
    private static ResponseEntity<Result<?>> fail(int code, String msg) {
        return ResponseEntity.status(code).body(Result.error(code, msg));
    }

    private static String orDefault(String msg, String fallback) {
        return (msg == null || msg.isBlank()) ? fallback : msg;
    }

    @ExceptionHandler(RegisterRejectedException.class)
    public ResponseEntity<Result<?>> handleRegisterRejected(RegisterRejectedException e) {
        log.warn("注册被拒绝: {}", e.getMessage());
        return fail(ResultCode.BAD_REQUEST, e.getMessage());
    }

    /**
     * 业务异常的统一出口。
     *
     * <p>5xx 一律打完整堆栈，但对外文案只给安全的那句；只有 app.error.detail=true（开发环境）
     * 才把 cause 的原始 message 附上，避免生产环境把内部细节漏给客户端。
     */
    @ExceptionHandler(BizException.class)
    public ResponseEntity<Result<?>> handleBiz(BizException e) {
        int code = e.getCode();
        if (code >= ResultCode.ERROR) {
            log.error("业务异常 {}", code, e);
            String msg = e.getMessage();
            if (errorDetail && e.getCause() != null && e.getCause().getMessage() != null) {
                msg = msg + "：" + e.getCause().getMessage();
            }
            return fail(code, msg);
        }
        log.warn("业务异常 {}: {}", code, e.getMessage());
        return fail(code, e.getMessage());
    }

    //参数校验失败
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Result<?>> handleValidation(MethodArgumentNotValidException e) {
        String msg = e.getBindingResult().getFieldErrors().stream()
                .map(f -> f.getField() + " " + f.getDefaultMessage())
                .collect(Collectors.joining("; "));
        log.warn("参数校验失败: {}", msg);
        return fail(ResultCode.BAD_REQUEST, "参数校验失败: " + msg);
    }
    //缺少必填参数
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<Result<?>> handleMissingParam(MissingServletRequestParameterException e) {
        log.warn("缺少必填参数: {}", e.getParameterName());
        return fail(ResultCode.BAD_REQUEST, "缺少必填参数: " + e.getParameterName());
    }
    //缺少上传的文件 / 表单部分
    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<Result<?>> handleMissingPart(
            MissingServletRequestPartException e) {
        log.warn("缺少上传内容: {}", e.getRequestPartName());
        return fail(ResultCode.BAD_REQUEST, "缺少上传内容: " + e.getRequestPartName());
    }
    //请求不是 multipart
    @ExceptionHandler(MultipartException.class)
    public ResponseEntity<Result<?>> handleMultipart(MultipartException e) {
        log.warn("请求不是 multipart: {}", e.getMessage());
        return fail(ResultCode.BAD_REQUEST,
                "该接口需要 multipart/form-data 上传文件，请检查 Body 类型");
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Result<?>> handleTypeMismatch(
            MethodArgumentTypeMismatchException e) {
        log.warn("参数类型错误: {}={}", e.getName(), e.getValue());
        return fail(ResultCode.BAD_REQUEST, "参数类型错误: " + e.getName());
    }

    //请求体格式错误
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Result<?>> handleNotReadable(HttpMessageNotReadableException e) {
        log.warn("请求体格式错误: {}", e.getMessage());
        return fail(ResultCode.BAD_REQUEST, "请求体格式错误，请检查 JSON 格式");
    }
    //接口不存在
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Result<?>> handleNotFound(NoResourceFoundException e) {
        log.warn("接口不存在: {}", e.getResourcePath());
        return fail(ResultCode.NOT_FOUND, "接口不存在: " + e.getResourcePath());
    }
    //权限问题
    //@PreAuthorize 被拒时抛的是 AuthorizationDeniedException，它的 message 是
    //Spring Security 的英文内部文案（如 "Access Denied"），不能直接给用户看；
    //只有业务代码自己 throw 的 AccessDeniedException 才带我们写的那句话，需要透出。
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Result<?>> handleAccessDenied(AccessDeniedException e) {
        String msg = (e instanceof AuthorizationDeniedException)
                ? "没有权限"
                : orDefault(e.getMessage(), "没有权限");
        log.warn("权限不足，访问被拒绝: {}", msg);
        return fail(ResultCode.FORBIDDEN, msg);
    }
    //非法参数(如未知状态值)
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Result<?>> handleIllegalArgument(IllegalArgumentException e) {
        log.warn("非法参数: {}", e.getMessage());
        return fail(ResultCode.BAD_REQUEST, e.getMessage());
    }

    //状态冲突(非法流转 / 并发修改)
    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Result<?>> handleIllegalState(IllegalStateException e) {
        log.warn("状态冲突: {}", e.getMessage());
        return fail(ResultCode.CONFLICT, e.getMessage());
    }

    //唯一约束,键取自MySQL 报错里的 for key
    private static final Map<String, String> UNIQUE_HINTS = Map.of(
            "qc_report.uk_report_no",  "报告编号已存在",
            "sys_user.uk_username",    "用户名已存在",
            "sys_user.uk_email",       "邮箱已存在",
            // V19 新增：并发穿透（两个请求同时通过代码校验）时靠它兜底，
            // 否则会退化成含糊的「数据已存在」，排查时分不清是哪个字段撞了
            "sys_user.uk_phone",       "手机号已存在",
            "sys_user.uk_user_emp_no", "该工号已被其他账号绑定",
            "sys_employee.uk_emp_no",  "该工号已在名册中"
    );

    @ExceptionHandler(DuplicateKeyException.class)
    public ResponseEntity<Result<?>> handleDuplicateKey(DuplicateKeyException e) {
        String cause = String.valueOf(e.getMostSpecificCause().getMessage());
        //Duplicate entry 'x' for key 'qc_report.uk_report_no' -> 取出约束名
        String hint = UNIQUE_HINTS.entrySet().stream()
                .filter(en -> cause.contains(en.getKey()))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse("数据已存在");

        log.warn("[Conflict] {} | {}", hint, cause);
        return fail(ResultCode.CONFLICT,
                errorDetail ? hint + "（" + cause + "）" : hint);
    }

    //未预期报错
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Result<?>> handleException(Exception e) {
        //异常作为最后一个参数 → 打印完整堆栈
        log.error("未预期的异常", e);

        if (errorDetail) {
            // 开发环境-把异常类型和消息返回，方便定位
            return fail(ResultCode.ERROR, e.getClass().getSimpleName() + ": " + e.getMessage());
        }
        // 生产环境-不暴露内部细节
        return fail(ResultCode.ERROR, "系统异常，请联系管理员");
    }
    // 上传文件超过大小限制
    @ExceptionHandler(org.springframework.web.multipart.MaxUploadSizeExceededException.class)
    public ResponseEntity<Result<?>> handleMaxUploadSize(
            org.springframework.web.multipart.MaxUploadSizeExceededException e) {
        log.warn("上传文件超过大小限制: {}", e.getMessage());
        return fail(ResultCode.BAD_REQUEST, "上传文件过大，请压缩后重试");
    }
}