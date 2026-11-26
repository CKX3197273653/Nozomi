package org.mate.mate10.dto;

import lombok.Data;

@Data
public class TrendPointDTO {
    private String date;
    private long totalCount;
    private long defectCount;
}
