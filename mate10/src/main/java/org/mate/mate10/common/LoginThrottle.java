package org.mate.mate10.common;

import lombok.extern.slf4j.Slf4j;
import org.mate.mate10.entity.SysUser;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * 登录节流：<b>账号维度</b>（撞库）+ <b>IP 维度</b>（扫描 / 分布式爆破）。
 *
 * <p><b>为什么用 Redis 而不是本地 Map</b>：多实例部署时本地计数各算各的
 * （4 个实例 = 实际阈值 ×4），且重启即清零；Redis 天然共享、TTL 自动过期，
 * 项目也已经有 Redis 连接。
 *
 * <p><b>fail-open</b>：Redis 不可用时一律放行并打 warn。登录是可用性优先的接口，
 * 不能因为缓存故障让所有人登不进来 —— 与 B4 登出黑名单的取舍一致。
 * 代价是 Redis 挂掉期间没有节流，但它是「加固层」而非「唯一防线」。
 *
 * <p><b>为什么 key 用 userId</b>（{@link #accountKey}）：同一个账号可以用
 * 用户名或邮箱登录，若按输入串计数，攻击者两边各打 5 次就能拿到 10 次尝试机会。
 * 归一到一个桶之后，换大小写 / 换邮箱都只算一份。
 */
@Slf4j
@Component
public class LoginThrottle {

    private static final String FAIL = "login:fail:";
    private static final String LOCK = "login:lock:";
    private static final String IP = "login:ip:";
    private static final String ENUM_IP = "enum:ip:";

    private final RedisTemplate<String, Object> redisTemplate;

    @Value("${app.security.login.account-max-failures:5}")
    private int maxFailures;
    @Value("${app.security.login.account-lock-minutes:15}")
    private int lockMinutes;
    @Value("${app.security.login.ip-limit-per-minute:20}")
    private int ipLimit;
    @Value("${app.security.login.enum-ip-limit-per-minute:30}")
    private int enumIpLimit;

    public LoginThrottle(RedisTemplate<String, Object> redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    /**
     * 计数桶：原子 +1，然后刷新 TTL。
     *
     * <p>TTL 用<b>无条件刷新</b>而不是「只在返回值 == 1 时设一次」：
     * 后者的 INCR 与 EXPIRE 之间若进程崩溃，会留下永不过期的 key ——
     * 那个账号就<b>永久锁死</b>。无条件刷新的副作用是窗口顺延，但方向对我们有利：
     * 攻击者越打，锁得越久。
     */
    private long incr(String key, Duration ttl) {
        Long n = redisTemplate.opsForValue().increment(key);
        redisTemplate.expire(key, ttl);
        return n == null ? 1L : n;
    }

    /**
     * 账号桶的 key。
     *
     * <p>查得到用户 → 用 {@code u{userId}}（用户名 / 邮箱 / 大小写全部归一）。
     * 查不到 → 用 {@code x{归一化输入}}，只是为了避免「不存在的用户名」全挤进同一个桶
     * 而把别人的锁定状态带进来；这类 key 有 15 分钟 TTL，不会无限堆积。
     */
    public String accountKey(SysUser user, String rawInput) {
        if (user != null && user.getId() != null) {
            return "u" + user.getId();
        }
        String s = rawInput == null ? "?" : rawInput.trim().toLowerCase(Locale.ROOT);
        return "x" + s;
    }

    /**
     * 锁定检查：命中即拒，<b>不比对密码</b>。
     *
     * <p>这是「锁定期间正确密码也返回 429」的实现点。若锁定期间还允许正确密码通过，
     * 「锁」就只剩提示意义 —— 攻击者拿到的成功率与不锁完全一样。
     * 对应的风险是「攻击者刷别人用户名把对方锁住」，用 IP 维度 + 日志审计缓解。
     */
    public void assertAccountNotLocked(String accountKey) {
        boolean locked;
        try {
            locked = Boolean.TRUE.equals(redisTemplate.hasKey(LOCK + accountKey));
        } catch (Exception e) {
            log.warn("[Throttle] 锁定状态查询失败，按未锁定处理: {}", e.getMessage());
            return;
        }
        if (locked) {
            long minutes = remainingMinutes(LOCK + accountKey);
            throw new BizException(ResultCode.TOO_MANY_REQUESTS,
                    "登录失败次数过多，该账号已临时锁定"
                            + (minutes > 0 ? "，" + minutes + " 分钟后重试" : "，请稍后重试"));
        }
    }

    /** 登录请求的 IP 限速：每次请求都计数（不论成败），超限即拒。 */
    public void checkLoginIp(String ip) {
        long n;
        try {
            n = incr(IP + ip, Duration.ofMinutes(1));
        } catch (Exception e) {
            log.warn("[Throttle] IP 计数失败，放行: {}", e.getMessage());
            return;
        }
        if (n > ipLimit) {
            log.warn("[Throttle] IP {} 触发登录限速（第 {} 次/分钟）", ip, n);
            throw new BizException(ResultCode.TOO_MANY_REQUESTS, "登录请求过于频繁，请 1 分钟后再试");
        }
    }

    /** 免认证查询接口（如 check-username）的 IP 限速：防批量枚举用户名。 */
    public void checkEnumIp(String ip) {
        long n;
        try {
            n = incr(ENUM_IP + ip, Duration.ofMinutes(1));
        } catch (Exception e) {
            log.warn("[Throttle] 枚举计数失败，放行: {}", e.getMessage());
            return;
        }
        if (n > enumIpLimit) {
            log.warn("[Throttle] IP {} 触发查询限速（第 {} 次/分钟）", ip, n);
            throw new BizException(ResultCode.TOO_MANY_REQUESTS, "查询过于频繁，请 1 分钟后再试");
        }
    }

    /** 登录失败：计数 +1；达到阈值就写锁定键（TTL 与失败窗口一致）。 */
    public void onLoginFailure(String accountKey) {
        try {
            long n = incr(FAIL + accountKey, Duration.ofMinutes(lockMinutes));
            if (n >= maxFailures) {
                redisTemplate.opsForValue()
                        .set(LOCK + accountKey, "1", Duration.ofMinutes(lockMinutes));
                log.warn("[Throttle] 账号 {} 连续失败 {} 次，锁定 {} 分钟", accountKey, n, lockMinutes);
            }
        } catch (Exception e) {
            log.warn("[Throttle] 失败计数写入失败: {}", e.getMessage());
        }
    }

    /**
     * 登录成功：清零失败计数与锁定状态。
     *
     * <p>不清零会出现「手抖 4 次 → 隔天成功 → 再手抖 1 次就被锁」的累积陷阱，
     * 用户完全无法理解。
     */
    public void onLoginSuccess(String accountKey) {
        try {
            redisTemplate.delete(List.of(FAIL + accountKey, LOCK + accountKey));
        } catch (Exception e) {
            log.warn("[Throttle] 计数清零失败: {}", e.getMessage());
        }
    }

    private long remainingMinutes(String key) {
        try {
            Long sec = redisTemplate.getExpire(key, TimeUnit.SECONDS);
            return sec == null || sec < 0 ? 0 : (sec + 59) / 60;
        } catch (Exception e) {
            return 0;
        }
    }
}