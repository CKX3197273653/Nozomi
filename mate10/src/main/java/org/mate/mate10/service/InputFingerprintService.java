package org.mate.mate10.service;

import java.nio.file.Path;

/**
 * 输入指纹 —— 「这次喂给 AI 的东西」的指纹，用于在调用模型之前短路。
 *
 * <p>与 {@link ReportDataFingerprintService} 的区别（两者不能互换）：
 * 那个哈希的是「分析结果」（报告字段 + 缺陷 + 参数），服务于「复用既有结论」，
 * 第一次分析时它还不存在；这个哈希的是「分析输入」（文件字节 + prompt + 口径），
 * 必须在调 AI 之前就能算出来。</p>
 *
 * <p>本接口是<b>纯函数</b>：不依赖 Spring、不依赖 {@code ChatModel}。
 * 模型标识由调用方从 {@link AnalyzeModelTagSource} 取好再传进来 ——
 * 这样「生产 tag」和「消费 tag」彻底分开，单测不需要任何 mock。</p>
 */
public interface InputFingerprintService {

    /**
     * 计算输入指纹。
     *
     * @param file            原始文件路径（{@code AttachmentResolver.resolve} 的结果，可能为 null）
     * @param effectivePrompt 生效后的 prompt（已做过默认值合并，不是消息里的原始值）
     * @param modelTag        分析所用模型的口径标识，来自 {@link AnalyzeModelTagSource#tag()}
     * @return 64 位小写 hex；<b>算不出来时返回 null</b>（文件不存在 / 无权限 / 路径为空），
     *         调用方据此降级为「不短路、照常分析」
     */
    String fingerprint(Path file, String effectivePrompt, String modelTag);

    /**
     * 口径标识，落进 {@code qc_report.input_fingerprint_ver}，形如
     * {@code b1|p1|open_ai:deepseek-chat}。
     *
     * <p>必须传<b>与本次指纹同一个</b> {@code modelTag} —— 同一次计算里只取一次，
     * 保证「哈希里用的模型」和「ver 列里记的模型」不会是两个来源。</p>
     */
    String versionTag(String modelTag);
}
