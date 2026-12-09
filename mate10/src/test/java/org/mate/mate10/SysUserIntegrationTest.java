package org.mate.mate10;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mate.mate10.common.RegisterRejectedException;
import org.mate.mate10.entity.SysUser;
import org.mate.mate10.service.SysUserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles({"dev", "ollama"})
@TestPropertySource(properties = "JWT_SECRET_KEY=integration-test-secret-key-0123456789abcdef")
@Testcontainers
public class SysUserIntegrationTest {
    @Container
    static MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0")
            .withUsername("mate10db")
            .withImagePullPolicy(imageName -> false);

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", mysql::getJdbcUrl);
        registry.add("spring.datasource.username", mysql::getUsername);
        registry.add("spring.datasource.password", mysql::getPassword);
    }
    @Autowired
    SysUserService sysUserService;

    @Test
    @DisplayName("注册 + 登录走真实 MySQL")
    void registerThenLogin() {
        SysUser u = new SysUser();
        u.setUsername("it_user_001");
        u.setPassword("pass123456");
        u.setNickname("集成测试");

        sysUserService.addUser(u);              // 校验失败会抛 BizException → 测试自然失败
        assertThat(u.getId()).isNotNull();      // save 回填了主键 = 真的插进库了

        SysUser logged = sysUserService.login("it_user_001", "pass123456");
        assertThat(logged).isNotNull();
        assertThat(logged.getUsername()).isEqualTo("it_user_001");
    }

    @Test
    @DisplayName("工号不在名册 → 抛异常且 sys_user 回滚（INSERT 已执行但不留痕）")
    void registerByRosterRollsBackWhenEmpNoNotFound() {
        long before = sysUserService.count();

        SysUser u = new SysUser();
        u.setUsername("it_rollback_001");
        u.setPassword("pass123456");            // 8~16 位、无空格，过 PasswordPolicy
        u.setNickname("回滚测试");               // 2~20 字
        u.setPhone("13900000001");              // 必填（注册校验是一刀切）
        u.setEmail("it_rollback_001@example.com");

        assertThatThrownBy(() -> sysUserService.registerByRoster(u, "E99999"))
                .isInstanceOf(RegisterRejectedException.class)
                .hasMessageContaining("工号不存在");

        // 判据一：INSERT 真的执行过（自增主键被回填）—— 否则下面「count 不变」毫无意义
        assertThat(u.getId()).isNotNull();

        // 判据二：事务回滚，库里既没多行、也查不到这个 username
        assertThat(sysUserService.count()).isEqualTo(before);
        assertThat(sysUserService.lambdaQuery()
                .eq(SysUser::getUsername, "it_rollback_001").count()).isZero();
    }
}
