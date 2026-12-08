package org.mate.mate10.config;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;

    // 注册开关已移到 SysUserController：那里能给出「注册未开放」这种能指路的文案，
    // 而这里只能用 denyAll() 得到笼统的「没有权限」。同一个开关不留两个 owner。

    // 构造注入过滤器
    public SecurityConfig(JwtAuthenticationFilter jwtAuthenticationFilter) {
        this.jwtAuthenticationFilter = jwtAuthenticationFilter;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                // 关闭 CSRF（前后端分离 + JWT 无状态，不需要）
                .csrf(csrf -> csrf.disable())
                // 启用 CORS：配置由 CorsConfig#corsConfigurationSource 提供。
                // 少了这一行，预检 OPTIONS 会先被 anyRequest().authenticated() 拦成 401
                // → 跨域请求永远到不了 MVC 层，CorsConfig 等于形同虚设（死配置）。
                .cors(Customizer.withDefaults())
                // 无状态会话（JWT 不需要 Session）
                .sessionManagement(session ->
                        session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // 授权规则
                .authorizeHttpRequests(auth -> auth
                        //异步/错误派发不会再重复授权
                        .dispatcherTypeMatchers(DispatcherType.ASYNC, DispatcherType.ERROR).permitAll()
                        // 放行：登录、注册、Swagger
                        // logout 也放行：登出必须【幂等】—— token 已过期时也要能"登出"（返回 200），
                        // 否则前端会吃到 401 触发"登录已过期"提示 + 跳转，产生噪音
                        .requestMatchers("/blocker/user/login", "/blocker/user/register", "/blocker/user/logout").permitAll()
                        .requestMatchers("/actuator/health", "/actuator/prometheus").permitAll()
                        .requestMatchers("/swagger-ui/**", "/swagger-ui.html", "/v3/api-docs/**").permitAll()                        // 其他全部需要认证
                        .anyRequest().authenticated()
                )
                //区分 401 和 403
                .exceptionHandling(ex -> ex
                        // 未认证（没带 token / token 无效或过期）→ 401
                        .authenticationEntryPoint((request, response, authException) -> {
                            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                            response.setContentType("application/json;charset=UTF-8");
                            response.getWriter().write("{\"code\":401,\"msg\":\"登录已过期，请重新登录\"}");
                        })
                        // 已认证但没有权限 → 403
                        .accessDeniedHandler((request, response, accessDeniedException) -> {
                            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                            response.setContentType("application/json;charset=UTF-8");
                            response.getWriter().write("{\"code\":403,\"msg\":\"没有权限\"}");
                        })
                )
                // 把 JWT 过滤器加到用户名密码过滤器之前
                .addFilterBefore(jwtAuthenticationFilter,
                        UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public BCryptPasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(10);
    }
}