package org.mate.mate10.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

/**
 * CORS 白名单【从配置读】，按 profile 分家。
 *
 * <p>之前三条来源硬编码在 Java 里，prod 也跟着放开 192.168.* / 10.* 且带凭证。
 * 现在：
 * <ul>
 *   <li>不配（默认空串）→ 不放开任何跨域来源，跨域预检一律 403（同源请求不受影响）</li>
 *   <li>dev 在 application-dev.yml 写内网通配</li>
 *   <li>prod 只写真实域名，或留空（同源部署用不到 CORS）</li>
 * </ul>
 *
 * <p>注意：必须配合 SecurityConfig 的 {@code .cors()} 才生效 —— 否则预检 OPTIONS
 * 会先被 {@code anyRequest().authenticated()} 拦成 401，根本到不了 CORS 处理。
 */
@Configuration
public class CorsConfig {

    private final String[] allowedOriginPatterns;

    public CorsConfig(@Value("${app.cors.allowed-origin-patterns:}") String[] patterns) {
        //空串会被 StringToArrayConverter 拆成 [""]，必须过滤 —— 否则等于
        //"配了一个永远匹配不上的来源"，而不是"不开放"
        this.allowedOriginPatterns = Arrays.stream(patterns == null ? new String[0] : patterns)
                .filter(StringUtils::hasText)
                .map(String::trim)
                .toArray(String[]::new);
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        if (allowedOriginPatterns.length > 0) {
            //只用 patterns 不用 origins：patterns 支持通配，且 allowCredentials(true) 下合法
            config.setAllowedOriginPatterns(Arrays.asList(allowedOriginPatterns));
            config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
            config.setAllowedHeaders(List.of("*"));
            config.setAllowCredentials(true);
            config.setMaxAge(3600L);
        }
        //为空时 config 没有任何来源 → 跨域预检被拒；同源请求不经过 CORS 校验，照常可用
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}