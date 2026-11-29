package org.mate.mate10.dto.eval;

import lombok.AllArgsConstructor;
import lombok.Data;

//单次耗时  检测耗时
@Data
@AllArgsConstructor
public class CaseTiming {
    private Integer id;
    private String question;
    private long ms;
}