package org.mate.mate10.service.Impl;

/**
 * 解析器版本 —— 输入指纹口径的一部分，<b>唯一 owner 就是这个常量</b>。
 *
 * <p>为什么与 {@link FileParseServiceImpl} 同包、且刻意不给配置项留口子：
 * 它的语义是「解析代码的版本」，只应该随代码变。放配置里会出现「代码改了、配置忘了」；
 * 而配置被误改的代价是库里<b>所有</b>指纹同时失效 —— 现在只有几条报告无所谓，
 * 真落地后等于全量重算、真实花费。</p>
 *
 * <p>什么时候必须改：任何会改变「同一份文件解析出的文本」的改动 ——
 * 正则 / 归一化 / 替换链 / 编码处理 / 字段优先级调整
 * （例如 CJK_GAP 误吞表格 TAB 那次修复）。改了当天就 bump，
 * 老指纹会自动对不上，下次分析自动重算，不需要手工清库。</p>
 */
final class ParserVersion {

    /** 从引入输入指纹这天起计数：p1 → p2 → p3 …（只增不减） */
    static final String CODE = "p1";

    private ParserVersion() {
    }
}
