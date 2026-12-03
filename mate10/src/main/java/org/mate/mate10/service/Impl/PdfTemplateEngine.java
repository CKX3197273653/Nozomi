package org.mate.mate10.service.Impl;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Entities;
import org.mate.mate10.config.PdfProperties;
import org.springframework.stereotype.Component;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Map;
import java.util.Properties;

@Component
public class PdfTemplateEngine {

    private final PdfProperties props;

    public PdfTemplateEngine(PdfProperties props) {
        this.props = props;
    }

    public Properties loadMessages() {
        Properties p = new Properties();
        try (var in = Files.newInputStream(props.messagesPath());
             var rd = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            p.load(rd);
        } catch (Exception e) {
            throw new IllegalStateException("读取文案失败: " + props.messagesPath(), e);
        }
        return p;
    }

    public String loadTemplate() {
        try {
            return Files.readString(props.templatePath(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("读取模板失败: " + props.templatePath(), e);
        }
    }

    public String replace(String html, Map<String, String> values) {
        for (Map.Entry<String, String> e : values.entrySet()) {
            html = html.replace("${" + e.getKey() + "}", e.getValue());
        }
        return html;
    }

    public static String esc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;");
    }

    public String normalize(String html) {
        Document doc = Jsoup.parse(html, "", org.jsoup.parser.Parser.xmlParser());
        doc.outputSettings().syntax(Document.OutputSettings.Syntax.xml);
        doc.outputSettings().escapeMode(Entities.EscapeMode.xhtml);
        doc.outputSettings().charset(StandardCharsets.UTF_8);
        return doc.html();
    }
}