package org.mate.mate10.service.Impl;

import lombok.extern.slf4j.Slf4j;
import org.mate.mate10.service.InputFingerprintService;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * 输入指纹实现 —— 无状态、无依赖，{@code new} 出来就能测。
 *
 * <p>口径：{@code sha256(文件字节 ‖ 生效prompt ‖ ParserVersion.CODE ‖ modelTag)}。
 * 四个变量全部进哈希：prompt 变了是不同输入，解析逻辑变了是不同输入，
 * 换模型了也是不同输入（同一份报告，ollama 与 cloud 的结论可能完全不同）。</p>
 */
@Slf4j
@Service
public class InputFingerprintServiceImpl implements InputFingerprintService {

    /**
     * 口径方案版本：哈希里「放什么 / 怎么拼」变了（加字段、拆字段、换算法）就 bump。
     * 与 {@link ParserVersion#CODE} 的区别：那个管「解析逻辑」，这个管「指纹算法本身」。
     */
    static final String SCHEME = "b1";

    private static final int BUF = 8192;

    @Override
    public String fingerprint(Path file, String effectivePrompt, String modelTag) {
        if (file == null) {
            //拿不到路径 = 算不出指纹 = 不能短路; 只警告, 让主流程继续走
            log.warn("[InputFp] 文件路径为空，跳过指纹（调用方应按未命中处理）");
            return null;
        }
        if (modelTag == null || modelTag.isBlank()) {
            //不返回 null（文件本身能读，指纹是有意义的），但必须留痕：这条指纹区分不了模型
            log.warn("[InputFp] modelTag 为空 —— 指纹仍会计算，但换模型后无法自动失效");
        }
        try (InputStream in = Files.newInputStream(file)) {
            return doHash(in, hashFields(effectivePrompt, modelTag));
        } catch (IOException e) {
            //文件被删 / 无权限: 确定性缺失, 不是本方法的错 -> 返回 null 让调用方降级
            log.warn("[InputFp] 读取文件失败，跳过指纹 file={} 原因={}", file, e.toString());
            return null;
        }
    }

    @Override
    public String versionTag(String modelTag) {
        return SCHEME + "|" + ParserVersion.CODE + "|" + (modelTag == null ? "" : modelTag);
    }

    /**
     * 「哪几样东西进哈希」集中在这里，变成一个可断言的事实，
     * 而不是散落在方法体里 —— 这样「解析器版本有没有真的进去」有判据可查。
     */
    static String[] hashFields(String effectivePrompt, String modelTag) {
        return new String[]{effectivePrompt, ParserVersion.CODE, modelTag};
    }

    /** 包内可见：供单测直接验「字段边界不碰撞 / 任一项变化摘要必变」，与主流程共用同一段逻辑 */
    static String hashOf(byte[] fileBytes, String... fields) {
        return doHash(new ByteArrayInputStream(fileBytes), fields);
    }

    /**
     * 核心：先吃文件字节（流式），再按顺序吃各字段。
     * 字段用长度前缀包一层，否则 "ab"+"c" 与 "a"+"bc" 会撞成同一摘要。
     */
    private static String doHash(InputStream in, String... fields) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[BUF];
            int n;
            while ((n = in.read(buf)) > 0) {
                md.update(buf, 0, n);           //流式, 10MB 也不整份读进内存
            }
            for (String f : fields) {
                md.update(field(f));
            }
            return HexFormat.of().formatHex(md.digest());   //64 hex, 不截断
        } catch (IOException e) {
            throw new IllegalStateException("读流失败", e);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    /** 长度前缀 + 内容；null 归一为空串（生效 prompt 理论上不会是 null） */
    static byte[] field(String s) {
        byte[] b = (s == null ? "" : s).getBytes(StandardCharsets.UTF_8);
        return ByteBuffer.allocate(4 + b.length).putInt(b.length).put(b).array();
    }
}
