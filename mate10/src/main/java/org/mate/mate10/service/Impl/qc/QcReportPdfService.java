package org.mate.mate10.service.Impl.qc;

import com.lowagie.text.pdf.BaseFont;
import lombok.extern.slf4j.Slf4j;
import org.mate.mate10.common.BizException;
import org.mate.mate10.common.ResultCode;
import org.mate.mate10.config.PdfProperties;
import org.mate.mate10.entity.qc.QcDefect;
import org.mate.mate10.entity.qc.QcProductionParam;
import org.mate.mate10.entity.qc.QcReport;
import org.mate.mate10.service.Impl.PdfTemplateEngine;
import org.springframework.stereotype.Service;
import org.xhtmlrenderer.pdf.ITextRenderer;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

@Slf4j
@Service
public class QcReportPdfService {

    private static final DateTimeFormatter DTF = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final PdfProperties props;
    private final PdfTemplateEngine engine;

    public QcReportPdfService(PdfProperties props, PdfTemplateEngine engine) {
        this.props = props;
        this.engine = engine;
    }

    public byte[] render(QcReport r, List<QcDefect> defects, QcProductionParam p) {
        Properties msg = engine.loadMessages();
        Map<String, String> v = new HashMap<>();
        for (String k : msg.stringPropertyNames()) {
            v.put(k, PdfTemplateEngine.esc(msg.getProperty(k)));
        }
        v.put("fontFamily", fontFamily());
        reportFields(v, r);
        paramFields(v, p);
        v.put("rows.defects", defectRows(defects, msg));

        String html = engine.normalize(engine.replace(engine.loadTemplate(), v));
        return toPdf(html);
    }

    private void reportFields(Map<String, String> v, QcReport r) {
        v.put("r.reportNo", esc(r.getReportNo()));
        v.put("r.productName", esc(r.getProductName()));
        v.put("r.productBatch", esc(r.getProductBatch()));
        v.put("r.productionLine", esc(r.getProductionLine()));
        v.put("r.inspector", esc(r.getInspector()));
        v.put("r.inspectTime", r.getInspectTime() == null ? "" : r.getInspectTime().format(DTF));
        v.put("r.severityLevel", esc(r.getSeverityLevel()));
        v.put("r.totalDefects", r.getTotalDefects() == null ? "0" : r.getTotalDefects().toString());
        v.put("r.scrap", r.getScrap() == null ? "" : r.getScrap().toString());
        v.put("r.status", esc(r.getStatus()));
    }

    private void paramFields(Map<String, String> v, QcProductionParam p) {
        v.put("p.temperature", p == null ? "" : qty(p.getTemperature(), p.getTemperatureUnit()));
        v.put("p.pressure", p == null ? "" : qty(p.getPressure(), p.getPressureUnit()));
        v.put("p.humidity", p == null ? "" : qty(p.getHumidity(), p.getHumidityUnit()));
        v.put("p.speed", p == null ? "" : qty(p.getSpeed(), p.getSpeedUnit()));
        v.put("p.operator", p == null ? "" : esc(p.getOperator()));
        v.put("p.remark", p == null ? "" : esc(p.getRemark()));
    }

    private String defectRows(List<QcDefect> defects, Properties msg) {
        if (defects == null || defects.isEmpty()) {
            return "<tr><td colspan=\"5\">" + esc(msg.getProperty("msg.noDefect")) + "</td></tr>";
        }
        String yes = esc(msg.getProperty("msg.yes"));
        String no = esc(msg.getProperty("msg.no"));
        StringBuilder sb = new StringBuilder();
        for (QcDefect d : defects) {
            sb.append("<tr>")
                    .append("<td>").append(esc(d.getDefectType())).append("</td>")
                    .append("<td>").append(esc(d.getDefectPosition())).append("</td>")
                    .append("<td>").append(esc(d.getSeverity())).append("</td>")
                    .append("<td>").append(esc(d.getDescription())).append("</td>")
                    .append("<td>").append(Integer.valueOf(1).equals(d.getIsConfirmed()) ? yes : no).append("</td>")
                    .append("</tr>");
        }
        return sb.toString();
    }

    private String fontFamily() {
        try {
            BaseFont bf = BaseFont.createFont(props.fontPath().toString(),
                    BaseFont.IDENTITY_H, BaseFont.EMBEDDED);
            Set<String> names = new LinkedHashSet<>();
            for (String[] n : bf.getFamilyFontName()) {
                if (n.length > 3 && n[3] != null && !n[3].isBlank()) names.add("\"" + n[3] + "\"");
            }
            if (bf.getPostscriptFontName() != null && !bf.getPostscriptFontName().isBlank()) {
                names.add("\"" + bf.getPostscriptFontName() + "\"");
            }
            String css = String.join(", ", names);
            log.info("[PDF] 字体族名 -> {}", css);
            return css;
        } catch (Exception e) {
            throw new BizException(ResultCode.ERROR, "读取字体失败: " + props.fontPath());
        }
    }

    private byte[] toPdf(String html) {
        try {
            ITextRenderer renderer = new ITextRenderer();
            renderer.getFontResolver().addFont(props.fontPath().toString(),
                    BaseFont.IDENTITY_H, BaseFont.EMBEDDED);
            renderer.setDocumentFromString(html);
            renderer.layout();
            try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                renderer.createPDF(out);
                return out.toByteArray();
            }
        } catch (Exception e) {
            log.error("[PDF] 渲染失败 dir={}", props.getTemplateDir(), e);
            throw new BizException(ResultCode.ERROR, "生成 PDF 失败: " + e.getMessage());
        }
    }

    private static String esc(String s) {
        return PdfTemplateEngine.esc(s);
    }

    private static String qty(BigDecimal v, String unit) {
        if (v == null) return "";
        return esc(v.toPlainString() + (unit == null || unit.isBlank() ? "" : " " + unit));
    }
}