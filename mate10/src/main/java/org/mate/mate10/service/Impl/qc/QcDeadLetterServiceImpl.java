package org.mate.mate10.service.Impl.qc;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.extern.slf4j.Slf4j;
import org.mate.mate10.entity.qc.QcDeadLetter;
import org.mate.mate10.mapper.qc.QcDeadLetterMapper;
import org.mate.mate10.service.qc.QcDeadLetterService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * 死信查询实现。
 *
 * <p>从 QcDlqController 下沉而来：把「拼条件 + 夹逼分页参数 + 打日志」三件事
 * 从 controller 搬到这里，controller 只留鉴权与参数接收。
 */
@Slf4j
@Service
public class QcDeadLetterServiceImpl implements QcDeadLetterService {

    @Autowired
    private QcDeadLetterMapper qcDeadLetterMapper;

    @Override
    public Page<QcDeadLetter> list(String status, long page, long size) {
        LambdaQueryWrapper<QcDeadLetter> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(status)) {
            wrapper.eq(QcDeadLetter::getStatus, status);
        }
        wrapper.orderByDesc(QcDeadLetter::getId);

        // size 兜底上限 100：这个表再大也不该一次拉全量
        Page<QcDeadLetter> result = qcDeadLetterMapper.selectPage(
                new Page<>(Math.max(page, 1), Math.min(Math.max(size, 1), 100)), wrapper);

        log.info("[DLQ] 查询 page={} size={} status={} total={}",
                result.getCurrent(), result.getSize(), status, result.getTotal());
        return result;
    }
}
