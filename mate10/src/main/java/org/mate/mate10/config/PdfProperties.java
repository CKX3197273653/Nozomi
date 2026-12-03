package org.mate.mate10.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.nio.file.Paths;

@Data
@Component
@ConfigurationProperties(prefix = "app.pdf")
public class PdfProperties {
    //模板目录（在 jar 外，改文案不用重新打包）
    private String templateDir = ".config/pdf";
    //主模板文件名
    private String template = "report.html";
    //文案键值对文件名
    private String messages = "report.properties";
    //字体路径（相对 templateDir）
    private String font = "fonts/NotoSansSC-Regular.ttf";

    public Path templatePath() {
        return Paths.get(templateDir, template);
    }

    public Path messagesPath() {
        return Paths.get(templateDir, messages);
    }

    public Path fontPath() {
        return Paths.get(templateDir, font);
    }
}