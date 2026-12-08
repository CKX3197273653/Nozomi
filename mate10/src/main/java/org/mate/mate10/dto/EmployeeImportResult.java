package org.mate.mate10.dto;

import java.util.List;

public record EmployeeImportResult(
        int received,
        int inserted,
        int skipped,
        List<String> skippedEmpNos
) {
}
