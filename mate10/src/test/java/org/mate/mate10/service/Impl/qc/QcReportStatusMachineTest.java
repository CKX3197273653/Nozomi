package org.mate.mate10.service.Impl.qc;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mate.mate10.entity.qc.QcReport;
import org.mate.mate10.mapper.qc.QcReportMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;

@ExtendWith(MockitoExtension.class)
class QcReportStatusMachineTest {
    @BeforeAll
    static void initMybatisPlusTableInfo() {
        //纯单测没有 Spring 启动流程,手动把 QcReport 的表元数据塞进缓存
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), ""), QcReport.class);
    }
    @Mock
    private QcReportMapper qcReportMapper;

    @InjectMocks
    private QcReportStatusMachine machine;

    private QcReport reportWithStatus(String status) {
        QcReport r = new QcReport();
        r.setId(1L);
        r.setStatus(status);
        return r;
    }

    @Test
    void unknownStatus_throwsIllegalArgument() {
        assertThrows(IllegalArgumentException.class, () -> machine.transition(1L, "哈哈哈"));
    }

    @Test
    void reportMissing_returnsFalse() {
        when(qcReportMapper.selectById(1L)).thenReturn(null);
        assertFalse(machine.transition(1L, "PROCESSING"));
    }

    @Test
    void illegalTransition_throwsIllegalState() {
        when(qcReportMapper.selectById(1L)).thenReturn(reportWithStatus("COMPLETED"));
        assertThrows(IllegalStateException.class, () -> machine.transition(1L, "PENDING"));
    }

    @Test
    void casLost_throwsIllegalState() {
        //模拟"读到的旧状态在更新前被并发抢走" → UPDATE 影响 0 行
        when(qcReportMapper.selectById(1L)).thenReturn(reportWithStatus("PENDING"));
        when(qcReportMapper.update(isNull(), any())).thenReturn(0);
        assertThrows(IllegalStateException.class, () -> machine.transition(1L, "PROCESSING"));
    }

    @Test
    void legalTransition_succeeds() {
        when(qcReportMapper.selectById(1L)).thenReturn(reportWithStatus("PENDING"));
        when(qcReportMapper.update(isNull(), any())).thenReturn(1);
        assertTrue(machine.transition(1L, "PROCESSING"));
    }
}
