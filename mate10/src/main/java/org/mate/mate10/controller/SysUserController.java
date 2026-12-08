package org.mate.mate10.controller;

import io.jsonwebtoken.Claims;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.mate.mate10.common.BizException;
import org.mate.mate10.common.ClientIp;
import org.mate.mate10.common.CurrentUserProvider;
import org.mate.mate10.common.LoginThrottle;
import org.mate.mate10.common.PasswordPolicy;
import org.mate.mate10.common.Result;
import org.mate.mate10.common.ResultCode;
import org.mate.mate10.entity.SysUser;
import org.mate.mate10.service.SysUserService;
import org.mate.mate10.util.JwtUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;
import org.mate.mate10.dto.RegisterRequest;

import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

@Slf4j
@RestController
@RequestMapping("/blocker/user")
public class SysUserController {
    @Autowired
    private SysUserService sysUserService;
    @Autowired
    private CurrentUserProvider currentUser;
    private final JwtUtil jwtUtil;
    private final RedisTemplate<String, Object> redisTemplate;
    private final LoginThrottle loginThrottle;

    //注册开关：默认 false —— 生产不配这个键就等于关闭；dev 在 application-dev.yml 显式打开。
    //之前这个键只在 SecurityConfig 里被注入、从未被读取，是个「看着有锁其实没锁」的死开关。
    @Value("${app.security.allow-register:false}")
    private boolean allowRegister;


    public SysUserController(SysUserService sysUserService, JwtUtil jwtUtil,
                             RedisTemplate<String, Object> redisTemplate,
                             LoginThrottle loginThrottle) {
        this.sysUserService = sysUserService;
        this.jwtUtil = jwtUtil;
        this.redisTemplate = redisTemplate;
        this.loginThrottle = loginThrottle;
    }

    @PostMapping("/login")
    public Result<?> login(
            @RequestParam String username,
            @RequestParam String password,
            HttpServletRequest request
    ) {
        if (!StringUtils.hasText(username) || !StringUtils.hasText(password)) {
            throw new BizException(ResultCode.BAD_REQUEST, "用户名/邮箱和密码不能空");
        }
        //① IP 维度【先】判：分布式爆破会不断换用户名，只有这一层拦得住
        loginThrottle.checkLoginIp(ClientIp.of(request));
        //② 账号维度：key 按 userId 归一（用户名/邮箱/大小写同一桶），
        //   锁定期间不比对密码直接拒 —— 否则"锁"只剩提示意义
        String accountKey = loginThrottle.accountKey(sysUserService.getByLogin(username), username);
        loginThrottle.assertAccountNotLocked(accountKey);

        SysUser user = sysUserService.login(username, password);
        if (user == null) {
            loginThrottle.onLoginFailure(accountKey);
            throw new BizException(ResultCode.UNAUTHORIZED, "用户名/邮箱,密码错误或用户被禁用");
        }
        //③ 成功即清零：否则"手抖 4 次 → 隔天成功 → 再抖 1 次就被锁"的累积陷阱没人能理解
        loginThrottle.onLoginSuccess(accountKey);

        Map<String, Object> claims = new HashMap<>();
        claims.put("userId", user.getId());
        claims.put("username", user.getUsername());
        claims.put("role", user.getUserRole());
        claims.put("ver", user.getTokenVersion() == null ? 0 : user.getTokenVersion());

        String token = jwtUtil.generateToken(claims);

        Map<String, Object> result = new HashMap<>();
        result.put("token", token);
        result.put("user", user);

        return Result.success(result);
    }

    @PostMapping("/register")
    public Result<?> register(@RequestBody RegisterRequest req) {
        //开关真正生效：默认 false = 生产自动关闭；dev 在 yml 里显式开
        if (!allowRegister) {
            throw new BizException(ResultCode.FORBIDDEN, "注册未开放，请联系管理员");
        }
        SysUser user = new SysUser();
        user.setUsername(req.getUsername());
        user.setPassword(req.getPassword());
        user.setNickname(req.getNickname());
        user.setPhone(req.getPhone());
        user.setEmail(req.getEmail());

        sysUserService.registerByRoster(user, req.getEmpNo());
        return Result.success("注册成功");
    }

    /**
     * 服务端登出：把当前 token 的 jti 写入 Redis 黑名单，TTL = token 剩余有效期。
     * <p>前端仍会删本地 token；这里解决的是「token 被截图/泄漏后依然能用到 7 天」。
     * <p><b>幂等</b>：没带 token、token 已过期、解析失败 → 一律返回成功。
     * 登出不该失败 —— 否则前端会吃到 401 触发「登录已过期」提示 + 重复跳转。
     */
    @PostMapping("/logout")
    public Result<?> logout(@RequestHeader(value = "Authorization", required = false) String header) {
        if (header == null || !header.startsWith("Bearer ")) {
            return Result.success("已登出");
        }
        try {
            Claims claims = jwtUtil.parseToken(header.substring(7));
            String jti = claims.getId();
            Date exp = claims.getExpiration();
            if (jti != null && !jti.isBlank() && exp != null) {
                long ttl = exp.getTime() - System.currentTimeMillis();
                if (ttl > 0) {
                    redisTemplate.opsForValue()
                            .set("logout:jti:" + jti, "1", ttl, TimeUnit.MILLISECONDS);
                    log.info("[Logout] 已拉黑 jti={}（剩余 {} 分钟）", jti, ttl / 60000);
                }
            }
        } catch (Exception e) {
            //token 已过期 / 签名不对 → 本来就用不了，登出照样算成功
            log.info("[Logout] token 无法解析，按已失效处理: {}", e.getMessage());
        }
        return Result.success("已登出");
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/add")
    public Result<?> add(@RequestBody SysUser sysUser) {
        sysUserService.addUser(sysUser);
        return Result.success();
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PutMapping("/update")
    public Result<?> updateUser(@RequestBody SysUser sysUser) {
        // 失败原因（用户名重复 / 邮箱占用 / 手机号占用 / 昵称长度）由 service 按性质抛对应 code
        sysUserService.updateUser(sysUser);
        return Result.success();
    }

    //改名字
    @GetMapping("/check-username")
    public Result<Boolean> checkUsername(@RequestParam String username, HttpServletRequest request) {
        //permitAll 的查询接口可被用来批量枚举用户名 → 按 IP 限速
        loginThrottle.checkEnumIp(ClientIp.of(request));
        boolean exists = sysUserService.existsByUsername(username);
        return Result.success(exists);
    }

    @PutMapping("/update-username")
    public Result<?> updateUsername(@RequestParam String username) {
        Long me = currentUser.userIdOrNull();
        if (me == null) {
            throw new BizException(ResultCode.UNAUTHORIZED, "请登录");
        }
        if (!StringUtils.hasText(username)) {
            throw new BizException(ResultCode.BAD_REQUEST, "用户名不能为空");
        }

        boolean success = sysUserService.updateUsername(me, username);
        if (!success) {
            throw new BizException(ResultCode.CONFLICT, "用户名已经存在或修改失败");
        }
        return Result.success();
    }


    @PutMapping("/updatePassword")
    public Result<?> updatePassword(
            @RequestParam String oldPassword,
            @RequestParam String newPassword
    ) {
        Long me = currentUser.userIdOrNull();
        if (me == null) {
            throw new BizException(ResultCode.UNAUTHORIZED, "未登录");
        }
        // 新密码策略是纯计算，先判；失败原因（旧密码错/用户不存在）由 service 按性质抛对应 code
        String pwdErr = PasswordPolicy.validate(newPassword);
        if (pwdErr != null) {
            throw new BizException(ResultCode.BAD_REQUEST, pwdErr);
        }
        sysUserService.updatePassword(me, oldPassword, newPassword);
        // 改成功后 token 立即失效，下一个请求会被 401 踢回登录页 —— 这是正确行为
        return Result.success("密码已修改，请用新密码重新登录");
    }

    /**
     * 禁用账号。
     *
     * <p>定位用 username 或 empNo，不用数据库主键：sys_user.id 是 19 位雪花
     * （如 2099515904314863618），超过 JS 安全整数 2^53，经前端 JSON.parse 会被静默取整
     * —— 参数"看着对、其实打错人"。而且管理员本来也不该知道库里的 ID。
     */
    @PreAuthorize("hasRole('ADMIN')")
    @PutMapping("/disable")
    public Result<?> disableUser(
            @RequestParam(required = false) String username,
            @RequestParam(required = false) String empNo) {
        SysUser target = resolveUser(username, empNo);

        Long me = currentUser.userIdOrNull();
        if (me != null && me.equals(target.getId())) {
            throw new AccessDeniedException("不能禁用自己");
        }
        boolean success = sysUserService.disableUser(target.getId());
        if (success) {
            log.info("[Admin] {} 禁用了 {}(empNo={}, id={})",
                    me, target.getUsername(), target.getEmpNo(), target.getId());
            return Result.success("已禁用（30 秒内生效，可用启用接口恢复）");
        }
        // 定位已在 resolveUser 里做过，能走到这里只剩"已经处于禁用状态"
        throw new BizException(ResultCode.CONFLICT, "禁用失败：该账号已是禁用状态");
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PutMapping("/enable")
    public Result<?> enableUser(
            @RequestParam(required = false) String username,
            @RequestParam(required = false) String empNo) {
        SysUser target = resolveUser(username, empNo);
        boolean success = sysUserService.enableUser(target.getId());
        if (!success) {
            // 定位已在 resolveUser 做过，走到这里只剩"本来就是正常状态"
            throw new BizException(ResultCode.CONFLICT, "启用失败：该账号已是正常状态");
        }
        log.info("[Admin] {} 启用了 {}(empNo={}, id={})",
                currentUser.userIdOrNull(), target.getUsername(), target.getEmpNo(), target.getId());
        return Result.success("已启用（30 秒内生效）");
    }

    // 原 DELETE /delete 已删除：它的实现就是 disableUser(软禁用)，与 /disable 完全等价，
    // 却对外宣称"删除"，是接口语义上的假话。停用账号请用 PUT /disable。

    // 无参 = 查自己；指定 username / empNo = 管理员查他人。
    // 语义从"本人或管理员"改成两条明路：普通人没有理由查别人，也就没有理由传别人的 id。
    @GetMapping("/get")
    public Result<SysUser> getUser(
            @RequestParam(required = false) String username,
            @RequestParam(required = false) String empNo) {
        Long me = currentUser.userIdOrNull();
        if (me == null) {
            throw new BizException(ResultCode.UNAUTHORIZED, "未登录");
        }
        SysUser user;
        if (!StringUtils.hasText(username) && !StringUtils.hasText(empNo)) {
            user = sysUserService.getById(me);
        } else {
            if (!currentUser.isAdmin()) {
                throw new AccessDeniedException("无权查看其他用户资料");
            }
            user = resolveUser(username, empNo);
        }
        if (user == null) {
            throw new BizException(ResultCode.NOT_FOUND, "用户不存在");
        }
        // 响应体里绝不能出现密码哈希。SysUserServiceImpl 无缓存注解，改内存对象不会污染缓存
        user.setPassword(null);
        return Result.success(user);
    }



    @PreAuthorize("hasRole('ADMIN')")
    @PutMapping("/resetPassword")
    public Result<?> resetPassword(
            @RequestParam(required = false) String username,
            @RequestParam(required = false) String empNo,
            @RequestParam String newPassword) {
        // 先校验密码策略：纯计算，不碰数据库，失败时没必要先查一次用户
        String pwdErr = PasswordPolicy.validate(newPassword);
        if (pwdErr != null) {
            throw new BizException(ResultCode.BAD_REQUEST, pwdErr);
        }
        SysUser target = resolveUser(username, empNo);
        if (!sysUserService.resetPassword(target.getId(), newPassword)) {
            // 定位已做过，这里的 false 只可能是"查完到更新之间被删了"
            throw new BizException(ResultCode.NOT_FOUND, "重置失败：该账号不存在或已被删除");
        }
        log.info("[Admin] {} 重置了 {}(id={}) 的密码",
                currentUser.userIdOrNull(), target.getUsername(), target.getId());
        return Result.success("密码已重置");
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PutMapping("/updateRole")
    public Result<?> updateRole(
            @RequestParam(required = false) String username,
            @RequestParam(required = false) String empNo,
            @RequestParam Integer role) {
        SysUser target = resolveUser(username, empNo);

        Long me = currentUser.userIdOrNull();
        if (me != null && me.equals(target.getId())) {
            throw new AccessDeniedException("不能修改自己的角色");
        }
        if (role == null || (role != 1 && role != 2)) {
            throw new BizException(ResultCode.BAD_REQUEST, "角色只能是 1(管理员) 或 2(普通用户)");
        }
        if (!sysUserService.updateRole(target.getId(), role)) {
            throw new BizException(ResultCode.NOT_FOUND, "修改失败：该账号不存在或已被删除");
        }
        log.info("[Admin] {} 把 {}(id={}) 的 role 改为 {}",
                me, target.getUsername(), target.getId(), role);
        return Result.success("角色已更新");
    }

    /**
     * 把「用户名 / 工号」解析成一个用户。
     *
     * <p>两个参数必须且只能给一个：若允许两个都给，"先按哪个查"就变成隐含约定，
     * 万一某人的用户名恰好等于另一个人的工号，行为不可预测。
     */
    private SysUser resolveUser(String username, String empNo) {
        boolean hasUsername = StringUtils.hasText(username);
        boolean hasEmpNo = StringUtils.hasText(empNo);
        if (hasUsername == hasEmpNo) {   // 两个都给、或两个都没给
            throw new BizException(ResultCode.BAD_REQUEST, "username 与 empNo 必须且只能给一个");
        }
        SysUser user = hasUsername
                ? sysUserService.getByUsername(username.trim())
                : sysUserService.getByEmpNo(empNo.trim());
        if (user == null) {
            throw new BizException(ResultCode.NOT_FOUND,
                    (hasUsername ? "用户名不存在: " : "工号不存在: ") + (hasUsername ? username : empNo));
        }
        return user;
    }

}
