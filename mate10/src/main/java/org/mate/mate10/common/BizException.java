package org.mate.mate10.common;

/**
 * 携带 HTTP 语义的业务异常。
 *
 * <p>为什么不用 {@code return Result.error(...)}：那样 Spring 会写出 HTTP 200，
 * 状态码只活在 body 里，网关 / 浏览器 / axios / 监控都看不出这是一次失败请求。
 * 抛出来之后由 {@code GlobalExceptionHandler} 统一转成「HTTP 状态码 == body.code」的响应。
 *
 * <p>为什么不复用 {@code IllegalArgumentException} / {@code IllegalStateException}：
 * 那两个在 handler 里已经分别绑定 400 / 409，一个异常类型只能对应一个状态码，
 * 而业务需要 401 / 404 / 409 / 500 各就各位，所以必须由抛出方自带 code。
 */
public class BizException extends RuntimeException {

    private final int code;

    public BizException(int code, String msg) {
        super(msg);
        this.code = code;
    }

    /**
     * 带原因构造：用于 5xx —— 对外只说安全文案，完整原因进日志。
     */
    public BizException(int code, String msg, Throwable cause) {
        super(msg, cause);
        this.code = code;
    }

    public int getCode() {
        return code;
    }
}