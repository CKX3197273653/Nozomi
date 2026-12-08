package org.mate.mate10.service.Impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.support.SFunction;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import java.time.LocalDateTime;
import java.util.Objects;
import lombok.extern.slf4j.Slf4j;
import org.mate.mate10.common.BizException;
import org.mate.mate10.common.PasswordPolicy;
import org.mate.mate10.common.ResultCode;
import org.mate.mate10.entity.SysUser;
import org.mate.mate10.mapper.SysUserMapper;
import org.mate.mate10.service.SysUserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.mate.mate10.common.UserCache;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.mate.mate10.common.RegisterRejectedException;
import org.mate.mate10.mapper.SysEmployeeMapper;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
public class SysUserServiceImpl extends ServiceImpl<SysUserMapper, SysUser>
        implements SysUserService {
    private final SysUserMapper sysUserMapper;
    private final PasswordEncoder passwordEncoder;
    private final SysEmployeeMapper sysEmployeeMapper;
    private final UserCache userCache;@Autowired
SysUserServiceImpl(SysUserMapper sysUserMapper,PasswordEncoder passwordEncoder,  SysEmployeeMapper sysEmployeeMapper, org.mate.mate10.common.UserCache userCache){
    this.sysUserMapper = sysUserMapper;
    this.passwordEncoder = passwordEncoder;
    this.sysEmployeeMapper = sysEmployeeMapper;
    this.userCache = userCache;
}
    // 登录
    @Override
    public SysUser login(String usernameOrEmail, String password) {
        SysUser user = sysUserMapper.selectByUsernameOrEmail(usernameOrEmail);
        if (user == null) {
            return null;
        }
        //密码对比
        if (!passwordEncoder.matches(password, user.getPassword())) {
            return null;
        }
        // 配合disableUser针对封禁用户
        if (user.getStatus() == 0) {
            return null;
        }
        LocalDateTime now = LocalDateTime.now();
        try {
            lambdaUpdate()
                    .eq(SysUser::getId, user.getId())
                    .set(SysUser::getLastLoginTime, now)
                    .update();
            user.setLastLoginTime(now);
        } catch (Exception e) {
            log.warn("[User] 记录登录时间失败 id={}", user.getId(), e);
        }
        return user;
    }
    // 按用户名查：uk_username 唯一，结果只可能是 0 或 1 条
    @Override
    public SysUser getByUsername(String username) {
        if (!StringUtils.hasText(username)) {
            return null;
        }
        return lambdaQuery().eq(SysUser::getUsername, username.trim()).one();
    }

    /**
     * 按用户名或邮箱查（与登录同一套匹配规则）。
     *
     * <p>只给登录节流算桶 key 用：拿到 userId 之后，用户名 / 邮箱 / 大小写
     * 都会归到同一个计数桶，避免"两边各打 5 次 = 10 次"的翻倍绕过。
     */
    @Override
    public SysUser getByLogin(String usernameOrEmail) {
        if (!StringUtils.hasText(usernameOrEmail)) {
            return null;
        }
        return sysUserMapper.selectByUsernameOrEmail(usernameOrEmail.trim());
    }

    // 按工号查：uk_user_emp_no 唯一；未走名册注册的账号该列为 NULL
    @Override
    public SysUser getByEmpNo(String empNo) {
        if (!StringUtils.hasText(empNo)) {
            return null;
        }
        return lambdaQuery().eq(SysUser::getEmpNo, empNo.trim()).one();
    }

    private boolean isUsernameDuplicate(String username, Long excludeUserId) {
        // 判空
        if (username == null || username.trim().isEmpty()) {
            return true;
        }
        LambdaQueryWrapper<SysUser> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper.eq(SysUser::getUsername, username.trim());
        // 排除自身ID
        if (excludeUserId != null) {
            queryWrapper.ne(SysUser::getId, excludeUserId);
        }
        return count(queryWrapper) > 0;
    }

    /**
     * 通用的「排除自己」唯一性判断：空白值不算重复（email/phone 允许留空）。
     * 唯一索引对 NULL 不生效，所以"不填"必须落到 NULL 而不是空串。
     */
    private boolean existsOther(SFunction<SysUser, ?> column, String val, Long excludeId) {
        if (!StringUtils.hasText(val)) {
            return false;
        }
        return lambdaQuery()
                .eq(column, val.trim())
                // 条件式的 ne：excludeId 为 null（新增场景）时不能生成 `id <> null`，
                // 那在 SQL 里恒为 NULL，条件形同虚设，会退化成"永远不算重复"
                .ne(excludeId != null, SysUser::getId, excludeId)
                .exists();
    }

    /**
     * 只有「值真的变了」才校验唯一性。
     * 原因：库里已存在历史重复数据（如 3 个同名昵称）时，
     * 若无条件校验，改一句手机号也会被重复的昵称拦住。
     */
    private void checkUnique(SFunction<SysUser, ?> column, String newVal,
                             String oldVal, Long id, String errMsg) {
        if (Objects.equals(oldVal, newVal)) {
            return;
        }
        if (existsOther(column, newVal, id)) {
            throw new BizException(ResultCode.CONFLICT, errMsg);
        }
    }

    /**
     * 昵称规则：非空 + 2~20 字符（与前端 Login.vue 的表单校验一致）。
     * 返回 null 表示合规；返回字符串表示错误文案。
     * 拆成「返回文案」而不是直接抛异常，是因为注册和管理员编辑
     * 各自需要不同的异常类型（RegisterRejectedException / BizException）。
     */
    private String nicknameError(String nickname) {
        String n = nickname == null ? null : nickname.trim();
        if (!StringUtils.hasText(n)) {
            return "昵称不能为空";
        }
        if (n.length() < 2 || n.length() > 20) {
            return "昵称长度需在 2~20 个字符之间";
        }
        return null;
    }

    /**
     * 昵称是「显示名」，允许重名（同名的"张师傅"可以有两位）；
     * 但必须有长度限制。
     */
    private String normalizeNickname(String nickname) {
        String err = nicknameError(nickname);
        if (err != null) {
            throw new BizException(ResultCode.BAD_REQUEST, err);
        }
        return nickname.trim();
    }

    // 增（管理员手工新增）
    @Override
    public void addUser(SysUser sysUser) {
        if (sysUser == null) {
            throw new BizException(ResultCode.BAD_REQUEST, "用户信息不能为空");
        }
        String username = sysUser.getUsername() == null ? null : sysUser.getUsername().trim();
        if (!StringUtils.hasText(username)) {
            throw new BizException(ResultCode.BAD_REQUEST, "用户名不能为空");
        }
        if (isUsernameDuplicate(username, null)) {
            throw new BizException(ResultCode.CONFLICT, "用户名已存在");
        }
        String email = StringUtils.hasText(sysUser.getEmail()) ? sysUser.getEmail().trim() : null;
        String phone = StringUtils.hasText(sysUser.getPhone()) ? sysUser.getPhone().trim() : null;
        // 与 updateUser 同一套规矩：email/phone 必须唯一（唯一索引兜底），昵称只校验长度
        if (existsOther(SysUser::getEmail, email, null)) {
            throw new BizException(ResultCode.CONFLICT, "邮箱已被使用");
        }
        if (existsOther(SysUser::getPhone, phone, null)) {
            throw new BizException(ResultCode.CONFLICT, "手机号已被使用");
        }
        String pwdErr = PasswordPolicy.validate(sysUser.getPassword());
        if (pwdErr != null) {
            throw new BizException(ResultCode.BAD_REQUEST, pwdErr);
        }
        if (StringUtils.hasText(sysUser.getNickname())) {
            sysUser.setNickname(normalizeNickname(sysUser.getNickname()));
        }
        sysUser.setUsername(username);
        sysUser.setEmail(email);
        sysUser.setPhone(phone);
        sysUser.setPassword(passwordEncoder.encode(sysUser.getPassword()));
        sysUser.setStatus(1);
        if (!save(sysUser)) {
            throw new BizException(ResultCode.BAD_REQUEST, "新增用户失败，请重试");
        }
        log.info("[User] 管理员新增用户 username={}", username);
    }
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long registerByRoster(SysUser user, String empNo) {
        //入参校验
        //入参校验 —— 注册是【一刀切】:表单上有的框都必须填
        if (!StringUtils.hasText(user.getUsername())) {
            throw new RegisterRejectedException("用户名不能为空");
        }
        // 昵称：只校验「非空 + 2~20」，不再校验唯一（显示名允许重名）
        String nickErr = nicknameError(user.getNickname());
        if (nickErr != null) {
            throw new RegisterRejectedException(nickErr);
        }
        user.setNickname(user.getNickname().trim());
        if (!StringUtils.hasText(user.getPhone())) {
            throw new RegisterRejectedException("手机号不能为空");
        }
        if (!StringUtils.hasText(user.getEmail())) {
            throw new RegisterRejectedException("邮箱不能为空");
        }
        if (!StringUtils.hasText(empNo)) {
            throw new RegisterRejectedException("员工工号不能为空");
        }
        //密码规则(非空 + 8~16 + 无空格)
        String pwdErr = PasswordPolicy.validate(user.getPassword());
        if (pwdErr != null) {
            throw new RegisterRejectedException(pwdErr);
        }


        String no = empNo.trim();

        //② 唯一性校验（给用户友好提示;真正的兜底靠数据库唯一索引）
        if (isUsernameDuplicate(user.getUsername(), null)) {
            throw new RegisterRejectedException("用户名已存在");
        }
        if (existsByEmail(user.getEmail())) {
            throw new RegisterRejectedException("邮箱已被注册");
        }
        // 昵称不校验唯一：同名的"张师傅"可以有两位
        if (existsByPhone(user.getPhone())) {
            throw new RegisterRejectedException("手机号已存在");
        }

        //服务端强制默认值 —— 【绝不信任客户端传来的 role / status / id】
        user.setId(null);              // ⚠防止客户端塞 id 覆盖已有用户
        user.setEmpNo(no);
        user.setStatus(1);
        user.setUserRole(2);
        user.setPassword(passwordEncoder.encode(user.getPassword()));

        if (!save(user)) {
            throw new RegisterRejectedException("注册失败，请重试");
        }

        //原子占用工号
        if (sysEmployeeMapper.occupy(no, user.getId()) == 0) {
            throw new RegisterRejectedException("工号不存在或已被注册，请联系管理员");
        }

        log.info("[Register] 员工自助注册成功 userId={} empNo={}", user.getId(), no);
        return user.getId();
    }
    //改
    @Override
    public void updateUser(SysUser sysUser) {
        if (sysUser == null || sysUser.getId() == null) {
            throw new BizException(ResultCode.BAD_REQUEST, "用户 id 不能为空");
        }
        Long id = sysUser.getId();
        SysUser exist = getById(id);
        if (exist == null) {
            throw new BizException(ResultCode.NOT_FOUND, "用户不存在");
        }
        String username = sysUser.getUsername() == null ? null : sysUser.getUsername().trim();
        if (!StringUtils.hasText(username)) {
            throw new BizException(ResultCode.BAD_REQUEST, "用户名不能为空");
        }
        // 昵称只校验长度，不校验唯一
        String nickname = normalizeNickname(sysUser.getNickname());
        // 空串一律归一成 null：唯一索引对 '' 生效、对 NULL 不生效，
        // 否则第二个「空邮箱」用户就会撞 uk_email，报成 500
        String email = StringUtils.hasText(sysUser.getEmail()) ? sysUser.getEmail().trim() : null;
        String phone = StringUtils.hasText(sysUser.getPhone()) ? sysUser.getPhone().trim() : null;

        checkUnique(SysUser::getUsername, username, exist.getUsername(), id, "用户名已存在");
        checkUnique(SysUser::getEmail, email, exist.getEmail(), id, "邮箱已被使用");
        checkUnique(SysUser::getPhone, phone, exist.getPhone(), id, "手机号已被使用");

        // 用 lambdaUpdate 显式 set：updateById 会忽略 null 字段 → "清空邮箱/手机号"永远写不进去
        boolean ok = lambdaUpdate()
                .eq(SysUser::getId, id)
                .set(SysUser::getUsername, username)
                .set(SysUser::getNickname, nickname)
                .set(SysUser::getPhone, phone)
                .set(SysUser::getEmail, email)
                .update();
        if (!ok) {
            throw new BizException(ResultCode.NOT_FOUND, "更新失败：用户不存在或已被删除");
        }
        log.info("[User] 更新用户 id={} username={}", id, username);
    }

    @Override
    public boolean existsByUsername(String username){
    return this.lambdaQuery()
            .eq(SysUser::getUsername,username)
            .exists();
    }

    @Override
    public boolean existsByEmail(String email) {
        if (!StringUtils.hasText(email)) {
            return false;
        }
        return this.lambdaQuery()
                .eq(SysUser::getEmail, email)
                .exists();
    }
    @Override
    public boolean updateUsername(Long userId, String username) {
        if (userId == null || username == null || username.isBlank()) {
            return false;
        }
        if (existsByUsername(username)) {
            return false;
        }
        return this.lambdaUpdate()
                .eq(SysUser::getId, userId)
                .set(SysUser::getUsername, username)
                .update();
    }

    @Override
    public boolean existsByPhone(String phone) {
        if (!StringUtils.hasText(phone)) {
            return false;
        }
        return this.lambdaQuery()
                .eq(SysUser::getPhone, phone)
                .exists();
    }

    // 改密码
    @Override
    public void updatePassword(Long userId, String oldPassword, String newPassword) {
        if (userId == null) {
            throw new BizException(ResultCode.UNAUTHORIZED, "未登录");
        }
        if (!StringUtils.hasText(oldPassword)) {
            throw new BizException(ResultCode.BAD_REQUEST, "旧密码不能为空");
        }
        if (!StringUtils.hasText(newPassword)) {
            throw new BizException(ResultCode.BAD_REQUEST, "新密码不能为空");
        }
        SysUser exist = getById(userId);
        if (exist == null) {
            // token 有效时几乎不可达（JwtAuthenticationFilter 已校验用户存在），留作兜底
            throw new BizException(ResultCode.NOT_FOUND, "用户不存在");
        }
        // 旧密码不匹配必须用 400，不能用 401：
        // 前端 request.js 的 401 分支会清 token 并踢回登录页，输错一次旧密码不该被踹下线
        if (!passwordEncoder.matches(oldPassword, exist.getPassword())) {
            throw new BizException(ResultCode.BAD_REQUEST, "旧密码不正确");
        }
        // 不改就会"提示成功但密码没变"，用户以为自己换了密码
        if (passwordEncoder.matches(newPassword, exist.getPassword())) {
            throw new BizException(ResultCode.BAD_REQUEST, "新密码不能与旧密码相同");
        }
        SysUser patch = new SysUser();
        patch.setId(userId);
        patch.setPassword(passwordEncoder.encode(newPassword));
        // updateById 返回 boolean（不是 Mapper 层的 int 行数）；false 说明目标在这两步之间被删了，
        // 不能静默 bump 版本并提示"已修改"
        if (!updateById(patch)) {
            throw new BizException(ResultCode.NOT_FOUND, "密码更新失败：用户不存在或已被删除");
        }
        bumpTokenVersion(userId);
    }
    //删
    @Override
    public boolean disableUser(Long userId) {
        if (userId == null) {
            return false;
        }
        SysUser updateUser = new SysUser();
        updateUser.setId(userId);
        updateUser.setStatus(0);
        boolean ok = updateById(updateUser);
        if (ok) {
            bumpTokenVersion(userId);
        }
        return ok;
    }

    @Override
    public boolean enableUser(Long userId) {
        if (userId == null) {
            return false;
        }
        SysUser existUser = getById(userId);
        if (existUser == null) {
            return false;
        }
        if (existUser.getStatus() != null && existUser.getStatus() == 1) {
            return false;
        }
        SysUser patch = new SysUser();
        patch.setId(userId);
        patch.setStatus(1);
       boolean ok = updateById(patch);
       if (ok) {
           userCache.evict(userId);
       }
       return ok;
    }

    // 原 deleteUser(Long) 已删除：实现就是 disableUser，是"软禁用"而非物理删除，
    // 名字骗人且没有调用方（前端 0 引用）。停用请走 disableUser。

    @Override
    public boolean resetPassword(Long userId, String newPassword) {
        if (userId == null || !StringUtils.hasText(newPassword)) {
            return false;
        }
        if (getById(userId) == null) {
            return false;
        }
        SysUser patch = new  SysUser();
        patch.setId(userId);
        patch.setPassword(passwordEncoder.encode(newPassword));
        boolean ok = updateById(patch);
        if (ok){
            bumpTokenVersion(userId);
        }
        return ok;
    }

    @Override
    public boolean updateRole(Long userId, Integer role) {
    if (userId == null ||  role == null) {
        return false;
    }
    if (getById(userId) == null) {
        return  false;
    }
    SysUser patch = new  SysUser();
    patch.setId(userId);
    patch.setUserRole(role);
    boolean ok = updateById(patch);
    if (ok) {
        userCache.evict(userId);
        log.info("角色已变更, userId={}, role={} (缓存失效, 权限立即生效)", userId, role);
    }
    return ok;
    }

    private void bumpTokenVersion(Long userId){
    if (userId == null) {
        return;
    }
    update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<SysUser>()
            .setSql("token_version = token_version + 1")
            .eq(SysUser::getId, userId));
    //不清除缓存,filter还会拿旧的 tokenVersion 对比 -> 版本机制要等30S才生效
        userCache.evict(userId);
        log.info("[Auth] token 版本已自增 userId={}（该用户旧 token 全部失效）", userId);
    }
}
