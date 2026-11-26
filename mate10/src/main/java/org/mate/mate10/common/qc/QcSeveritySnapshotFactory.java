package org.mate.mate10.common.qc;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.mate.mate10.entity.qc.QcDefect;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class QcSeveritySnapshotFactory {

    private final ObjectMapper objectMapper;

    public String build(QcSeverityRules.Damage damage, List<QcDefect> defects) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("fatal",   damage.fatal());
        snapshot.put("severe",  damage.severe());
        snapshot.put("general", damage.general());
        snapshot.put("minor",   damage.minor());
        snapshot.put("scrap",   damage.scrap());

        List<Map<String, Object>> items = new ArrayList<>();
        if (defects != null) {
            for (QcDefect defect : defects) {
                if (defect == null) {
                    continue;
                }
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("type",     defect.getDefectType());
                item.put("position", defect.getDefectPosition());
                item.put("severity", defect.getSeverity());
                items.add(item);
            }
        }
        snapshot.put("defects", items);

        try {
            return objectMapper.writeValueAsString(snapshot);
        } catch (Exception e) {
            //快照是观测手段, 失败不能连累主流程(等级写入)
            log.warn("[Severity] 快照序列化失败, 本次存 null: {}", e.getMessage());
            return null;
        }
    }
}