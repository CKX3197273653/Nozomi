package org.mate.mate10.service.Impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mate.mate10.common.UserCache;
import org.mate.mate10.entity.SysUser;
import org.mate.mate10.mapper.SysEmployeeMapper;
import org.mate.mate10.mapper.SysUserMapper;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class SysUserServiceImplTest {

    // 两个依赖都 mock
    private final SysUserMapper sysUserMapper = mock(SysUserMapper.class);
    private final PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
    private final SysEmployeeMapper  sysEmployeeMapper = mock(SysEmployeeMapper.class);
    private final UserCache userCache = mock(UserCache.class);

    // 构造器是包级私有
    private final SysUserServiceImpl service =
            new SysUserServiceImpl(sysUserMapper, passwordEncoder, sysEmployeeMapper, userCache);

    /**
     * 让 login() 里那段「记录最后登录时间」跑起来，需要两样东西，缺一不可：
     *
     * <p>① baseMapper —— IRepository.lambdaUpdate() 内部要 getBaseMapper()，
     * 没有就抛 "baseMapper can not be null"。而 login() 把这段包在 try-catch 里只打 WARN，
     * 于是测试「绿」了却没走到写路径 —— 这就是修复前的假绿。</p>
     *
     * <p>② TableInfo 缓存 —— LambdaUtils 要把 {@code SysUser::getId} 解析成列名 {@code id}，
     * 没有就抛 "can not find lambda cache for this entity"。</p>
     *
     * <p>单测没有 SqlSessionFactory / MapperScan，所以这两样都手工补。</p>
     */
    private void enableLoginTimeWrite() {
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), ""), SysUser.class);
        ReflectionTestUtils.setField(service, "baseMapper", sysUserMapper);
    }

    @Test
    @DisplayName("正例：写登录时间成功 → 返回用户，且 lastLoginTime 被回填")
    void login_success() {
        enableLoginTimeWrite();
        SysUser user = user("admin1", "$2a$10$hash", 1);
        when(sysUserMapper.selectByUsernameOrEmail("admin1")).thenReturn(user);
        when(passwordEncoder.matches("admin123", "$2a$10$hash")).thenReturn(true);

        SysUser result = service.login("admin1", "admin123");

        assertThat(result).isNotNull();
        assertThat(result.getUsername()).isEqualTo("admin1");
        assertThat(result.getLastLoginTime()).isNotNull();   // update() 之后才 set，非空 ⇒ 没抛异常
        verify(sysUserMapper).update(isNull(), any());       // 确实发起了写
    }

    @Test
    @DisplayName("反例：写登录时间失败 → 登录仍然成功，不把用户挡在门外")
    void login_writeTimeFails_stillReturnsUser() {
        // 故意不调 enableLoginTimeWrite()：模拟「记录登录时间」这条路真的坏了
        SysUser user = user("admin1", "$2a$10$hash", 1);
        when(sysUserMapper.selectByUsernameOrEmail("admin1")).thenReturn(user);
        when(passwordEncoder.matches("admin123", "$2a$10$hash")).thenReturn(true);

        SysUser result = service.login("admin1", "admin123");

        assertThat(result).isNotNull();                     // 登录不受影响（catch 的意图）
        assertThat(result.getLastLoginTime()).isNull();      // 时间没回填 —— 也证明上一条不是恒真
    }

    @Test
    @DisplayName("分支 1：用户不存在 → 返回 null，且不校验密码")
    void login_userNotFound() {
        when(sysUserMapper.selectByUsernameOrEmail("nobody")).thenReturn(null);

        SysUser result = service.login("nobody", "anyPassword");

        assertThat(result).isNull();
        //用户都不存在，就不该再去校验密码（省一次 BCrypt 计算）
        verify(passwordEncoder, never()).matches(anyString(), anyString());
    }

    @Test
    @DisplayName("分支 2：密码错误 → 返回 null，且不写登录时间")
    void login_wrongPassword() {
        SysUser user = user("admin1", "$2a$10$hash", 1);
        when(sysUserMapper.selectByUsernameOrEmail("admin1")).thenReturn(user);
        when(passwordEncoder.matches("wrongPassword", "$2a$10$hash")).thenReturn(false);

        assertThat(service.login("admin1", "wrongPassword")).isNull();
        verify(sysUserMapper, never()).update(any(), any());
    }

    @Test
    @DisplayName("分支 3：用户被禁用（status=0）→ 返回 null，且不写登录时间")
    void login_disabledUser() {
        SysUser user = user("admin1", "$2a$10$hash", 0);
        when(sysUserMapper.selectByUsernameOrEmail("admin1")).thenReturn(user);
        when(passwordEncoder.matches("admin123", "$2a$10$hash")).thenReturn(true);

        assertThat(service.login("admin1", "admin123")).isNull();
        verify(sysUserMapper, never()).update(any(), any());
    }

    //辅助方法

    private SysUser user(String username, String password, int status) {
        SysUser u = new SysUser();
        u.setId(1L);
        u.setUsername(username);
        u.setPassword(password);
        u.setStatus(status);
        return u;
    }
}