package org.mate.mate10.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
@Configuration
public class CorsConfig implements WebMvcConfigurer {
    @Override
    public void addCorsMappings(CorsRegistry registry){
        registry.addMapping("/**")//允许所有路径
                //只用 allowedOriginPatterns，不要再用 allowedOrigins：
                //allowedOrigins 是【精确字符串比对】，换一次网段/热点就得改一次代码 ——
                //白名单里堆的 4 个 IP（VMnet1/VMnet8/旧手机热点）就是这么攒出来的。
                //patterns 会把 * 按正则 .* 处理，且 allowCredentials(true) 也允许
                //（allowedOrigins("*") 在带凭证时被 Spring 禁止，patterns 是它留的口子）。
                //⚠ 仅限 dev 这样放开：生产环境应写死真实域名，否则任何来源都能带凭证打接口。
                .allowedOriginPatterns(
                        "http://localhost:5173",
                        "http://192.168.*.*:5173",   // 内网 / Windows 移动热点 192.168.137.1
                        "http://10.*.*.*:5173"       // 校园网 / 公司网常见 10.x 段
                )//允许 vite 项目来源（任意内网网段，免去手加 IP）
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")//允许的方法
                .allowedHeaders("*")//允许所有请求头
                .allowCredentials(true)//可以带有凭证
                .maxAge(3600);//请求缓存时间
    }
}
