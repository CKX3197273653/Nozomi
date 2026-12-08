package org.mate.mate10.common;

import jakarta.servlet.http.HttpServletRequest;

import java.util.regex.Pattern;

/**
 * 取「真实客户端 IP」，用于限流分桶。
 *
 * <p>为什么不能直接用 {@code getRemoteAddr()}：prod 走 Nginx 反代，
 * 后端看到的直连方是 Nginx（内网地址）—— <b>所有用户共用同一个 IP</b>，
 * 拿它做限流等于把全站算成一个桶，一个攻击者就能把所有人挡在门外。
 * 所以 Nginx 设了 {@code X-Real-IP $remote_addr} 时优先读它。
 *
 * <p>但 {@code X-Real-IP} 是请求头，客户端可以自己伪造。因此<b>只在直连方是
 * 回环 / 私有网段</b>（说明确实是本机或内网代理）时才信任这些头；
 * 直连公网时以 {@code getRemoteAddr()} 为准。前提是<b>后端不直接暴露公网</b>
 * （deploy 里是 Nginx 前置）。
 */
public final class ClientIp {

    /** 回环 + RFC1918 私有网段（Docker bridge 也落在这里）。 */
    private static final Pattern TRUSTED = Pattern.compile(
            "^127\\.|^10\\.|^192\\.168\\.|^172\\.(1[6-9]|2\\d|3[01])\\.|^::1$|^0:0:0:0:0:0:0:1$");

    private ClientIp() {
    }

    public static String of(HttpServletRequest request) {
        String remoteAddr = request.getRemoteAddr();
        if (remoteAddr == null || remoteAddr.isBlank()) {
            return "unknown";
        }
        if (!TRUSTED.matcher(remoteAddr).find()) {
            //直连公网：头不可信，只认 TCP 对端
            return remoteAddr;
        }
        String real = request.getHeader("X-Real-IP");
        if (real != null && !real.isBlank()) {
            return real.trim();
        }
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            //Nginx 用 $proxy_add_x_forwarded_for 会把真实 IP 追加在【最后】
            //→ 取最后一个，而不是第一个（第一个可能是攻击者自己填的）
            String[] parts = xff.split(",");
            String last = parts[parts.length - 1].trim();
            if (!last.isEmpty()) {
                return last;
            }
        }
        return remoteAddr;
    }
}