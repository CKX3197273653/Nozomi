package org.mate.mate10.service.qc;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.mate.mate10.entity.qc.QcDeadLetter;

/**
 * Kafka 死信查询（#17）。
 *
 * <p>只读 —— 重投/忽略按当前判断不做（DLT 消息 123 天 1 条，加重投是给自己造维护负担）。
 * 真需要"救活卡住的报告"，用 POST /api/qc/report/{id}/reanalyze 更通用。
 */
public interface QcDeadLetterService {

    /**
     * 死信分页列表。按 id 倒序 —— 最新失败的在最上面。
     *
     * @param status 可选：PENDING / IGNORED / REPLAYED
     * @param page   页码，小于 1 归一成 1
     * @param size   每页条数，夹逼到 [1, 100]（这个表再大也不该一次拉全量）
     * @return MyBatis-Plus 分页对象（含 total / pages / records）
     */
    Page<QcDeadLetter> list(String status, long page, long size);
}
