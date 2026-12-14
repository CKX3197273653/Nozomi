package org.mate.mate10.service.Impl;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InputFingerprintServiceImplTest {

    private static final String PARSER = "p3";
    private static final String MODEL = "deepseek-chat";

    private static InputFingerprintServiceImpl svc() {
        return new InputFingerprintServiceImpl(PARSER, MODEL);
    }

    private static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void 正例_同文件同prompt指纹稳定且为64位hex(@TempDir Path dir) throws IOException {
        Path f = dir.resolve("a.docx");
        Files.write(f, bytes("质检内容-ABC"));

        String first = svc().fingerprint(f, "提取所有缺陷");
        String second = svc().fingerprint(f, "提取所有缺陷");

        assertNotEquals(null, first, "同一输入必须能算出指纹");
        assertEquals(first, second, "同一输入的指纹必须稳定（含路径在内不能影响结果）");
        assertEquals(64, first.length(), "SHA-256 全量 hex = 64 位，不能截断");
        assertTrue(first.matches("[0-9a-f]{64}"), "必须是小写 hex");
    }

    @Test
    void 反例_prompt差一个字符指纹必变(@TempDir Path dir) throws IOException {
        Path f = dir.resolve("a.docx");
        Files.write(f, bytes("质检内容-ABC"));

        String a = svc().fingerprint(f, "提取所有缺陷");
        String b = svc().fingerprint(f, "提取所有缺陷。");   //只多一个句号

        assertNotEquals(a, b, "prompt 变了就是不同输入，不能短路");
    }

    @Test
    void 反例_文件内容差一个字节指纹必变(@TempDir Path dir) throws IOException {
        Path f1 = dir.resolve("a.docx");
        Path f2 = dir.resolve("b.docx");
        Files.write(f1, bytes("质检内容-ABC"));
        Files.write(f2, bytes("质检内容-ABD"));            //只改最后一个字节

        assertNotEquals(svc().fingerprint(f1, "x"), svc().fingerprint(f2, "x"),
                "文件内容变了就是不同输入，不能短路");
    }

    @Test
    void 反例_解析器版本不同指纹必变(@TempDir Path dir) throws IOException {
        Path f = dir.resolve("a.docx");
        Files.write(f, bytes("产品名称\t转向节（左）"));     //CJK_GAP 那类解析差异的典型样本

        String oldParser = new InputFingerprintServiceImpl("p3", MODEL).fingerprint(f, "x");
        String newParser = new InputFingerprintServiceImpl("p4", MODEL).fingerprint(f, "x");

        assertNotEquals(oldParser, newParser, "解析逻辑改了就 bump 版本号，老指纹必须自动失效");
    }

    @Test
    void 反例_模型标识不同指纹必变(@TempDir Path dir) throws IOException {
        Path f = dir.resolve("a.docx");
        Files.write(f, bytes("质检内容-ABC"));

        String ollama = new InputFingerprintServiceImpl(PARSER, "deepseek-r1:latest").fingerprint(f, "x");
        String cloud = new InputFingerprintServiceImpl(PARSER, "deepseek-chat").fingerprint(f, "x");

        assertNotEquals(ollama, cloud, "换模型后不能复用旧结果，指纹必须不同");
    }

    @Test
    void 反例_字段边界不碰撞() {
        //若直接把字段拼成字符串再哈希，"ab"+"c" 与 "a"+"bc" 会撞成同一摘要 —— 长度前缀就是为它
        String ab_c = InputFingerprintServiceImpl.hashOf(bytes("F"), "ab", "c");
        String a_bc = InputFingerprintServiceImpl.hashOf(bytes("F"), "a", "bc");
        assertNotEquals(ab_c, a_bc, "字段边界不同的两组值不能撞摘要");

        //字段顺序变了也必须不同（顺序本身是口径的一部分）
        String c_ab = InputFingerprintServiceImpl.hashOf(bytes("F"), "c", "ab");
        assertNotEquals(ab_c, c_ab, "字段顺序不同不能撞摘要");
    }

    @Test
    void 反例_文件不存在返回null(@TempDir Path dir) {
        assertNull(svc().fingerprint(dir.resolve("__no_such_file__.docx"), "x"),
                "算不出指纹必须返回 null，调用方据此降级为「不短路」");
        assertNull(svc().fingerprint(null, "x"),
                "路径为 null 同样返回 null，不能抛异常把主流程搞死");
    }

    @Test
    void 正例_口径标识含三要素() {
        assertEquals("b1|p3|deepseek-chat", svc().versionTag(),
                "口径标识 = 方案版本 | 解析器版本 | 模型标识，改任一项都要能看出来");
    }
}
