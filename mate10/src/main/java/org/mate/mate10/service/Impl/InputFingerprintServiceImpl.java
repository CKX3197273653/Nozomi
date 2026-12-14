package org.mate.mate10.service.Impl;

import lombok.extern.slf4j.Slf4j;
import org.mate.mate10.service.InputFingerprintService;
import org.springframework.beans.factory.annotation.Value;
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

@Slf4j
@Service
public class InputFingerprintServiceImpl implements InputFingerprintService {

    /**
     * 口径版本：哈希里「放什么」变了（加字段 / 换算法 / 拆字段）就 bump。
     * 老指纹会自动对不上 -> 自动重算，不需要手工清库。
     */
    static final String SCHEME = "b1";

    private static final int BUF = 8192;

    private final String parserVersion;
    private final String modelTag;

    public InputFingerprintServiceImpl(
            @Value("${app.ai.fingerprint.parser-version:p1}") String parserVersion,
            @Value("${app.ai.analyze-model-tag:unknown}") String modelTag) {
        this.parserVersion = parserVersion;
        this.modelTag = modelTag;
    }

    @Override
    public String fingerprint(Path file, String effectivePrompt) {
        if (file == null) {
            //拿不到路径 = 算不出指纹 = 不能短路; 只警告, 让主流程继续走(随后按既有规则进死信)
            log.warn("[InputFp] 文件路径为空，跳过指纹（调用方应按未命中处理）");
            return null;
        }
        try (InputStream in = Files.newInputStream(file)) {
            return doHash(in, effectivePrompt, parserVersion, modelTag);
        } catch (IOException e) {
            //文件被删 / 无权限: 属于确定性缺失, 不是本方法的错 -> 返回 null 让调用方降级
            log.warn("[InputFp] 读取文件失败，跳过指纹 file={} 原因={}", file, e.toString());
            return null;
        }
    }

    @Override
    public String versionTag() {
        return SCHEME + "|" + parserVersion + "|" + modelTag;
    }

    /** 包内可见：供单测直接验「字段边界不碰撞」，与主流程共用同一段 update 逻辑 */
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
