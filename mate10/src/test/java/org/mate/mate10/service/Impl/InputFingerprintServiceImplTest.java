package org.mate.mate10.service.Impl;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InputFingerprintServiceImplTest {

    private static final String MODEL = "open_ai:deepseek-chat";

    private static InputFingerprintServiceImpl svc() {
        return new InputFingerprintServiceImpl();
    }

    private static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void 正例_同文件同prompt同模型指纹稳定且为64位hex(@TempDir Path dir) throws IOException {
        Path f = dir.resolve("a.docx");
        Files.write(f, bytes("质检内容-ABC"));

        String first = svc().fingerprint(f, "提取所有缺陷", MODEL);
        String second = svc().fingerprint(f, "提取所有缺陷", MODEL);

        assertEquals(first, second, "同一输入的指纹必须稳定（文件路径不能影响结果）");
        assertEquals(64, first.length(), "SHA-256 全量 hex = 64 位，不能截断");
        assertTrue(first.matches("[0-9a-f]{64}"), "必须是小写 hex");
    }

    @Test
    void 反例_prompt差一个字符指纹必变(@TempDir Path dir) throws IOException {
        Path f = dir.resolve("a.docx");
        Files.write(f, bytes("质检内容-ABC"));

        String a = svc().fingerprint(f, "提取所有缺陷", MODEL);
        String b = svc().fingerprint(f, "提取所有缺陷。", MODEL);   //只多一个句号

        assertNotEquals(a, b, "prompt 变了就是不同输入，不能短路");
    }

    @Test
    void 反例_文件内容差一个字节指纹必变(@TempDir Path dir) throws IOException {
        Path f1 = dir.resolve("a.docx");
        Path f2 = dir.resolve("b.docx");
        Files.write(f1, bytes("质检内容-ABC"));
        Files.write(f2, bytes("质检内容-ABD"));            //只改最后一个字节

        assertNotEquals(svc().fingerprint(f1, "x", MODEL), svc().fingerprint(f2, "x", MODEL),
                "文件内容变了就是不同输入，不能短路");
    }

    @Test
    void 反例_模型标识不同指纹必变(@TempDir Path dir) throws IOException {
        Path f = dir.resolve("a.docx");
        Files.write(f, bytes("质检内容-ABC"));

        String ollama = svc().fingerprint(f, "x", "ollama:deepseek-r1:latest");
        String cloud = svc().fingerprint(f, "x", "open_ai:deepseek-chat");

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
    void 反例_哈希里任一项变化摘要必变() {
        String base = InputFingerprintServiceImpl.hashOf(bytes("F"), "prompt", ParserVersion.CODE, MODEL);

        assertNotEquals(base,
                InputFingerprintServiceImpl.hashOf(bytes("F"), "prompt!", ParserVersion.CODE, MODEL),
                "prompt 变了必须不同");
        assertNotEquals(base,
                InputFingerprintServiceImpl.hashOf(bytes("F"), "prompt", ParserVersion.CODE + "-next", MODEL),
                "parserVersion 变了必须不同");
        assertNotEquals(base,
                InputFingerprintServiceImpl.hashOf(bytes("F"), "prompt", ParserVersion.CODE, "open_ai:other"),
                "modelTag 变了必须不同");
    }

    @Test
    void 正例_hashFields第二项必须是解析器版本常量() {
        //这条用例专治「实现里把常量换成了字面量 / 把 parserVersion 漏掉」
        assertArrayEquals(
                new String[]{"提取所有缺陷", ParserVersion.CODE, MODEL},
                InputFingerprintServiceImpl.hashFields("提取所有缺陷", MODEL),
                "进哈希的三个字段必须且只能是 prompt / ParserVersion.CODE / modelTag");
    }

    @Test
    void 正例_指纹必须等价于按hashFields算出的摘要(@TempDir Path dir) throws IOException {
        //把「实现真的用了 hashFields」焊死：若 fingerprint 里漏掉任何一项（或换成别的值），这里必红
        byte[] content = bytes("质检内容-ABC");
        Path f = dir.resolve("a.docx");
        Files.write(f, content);

        String expected = InputFingerprintServiceImpl.hashOf(
                content, InputFingerprintServiceImpl.hashFields("提取所有缺陷", MODEL));

        assertEquals(expected, svc().fingerprint(f, "提取所有缺陷", MODEL),
                "fingerprint(文件, prompt, modelTag) 必须等价于 hashOf(字节, hashFields(prompt, modelTag))");
    }

    @Test
    void 反例_文件不存在返回null(@TempDir Path dir) {
        assertNull(svc().fingerprint(dir.resolve("__no_such_file__.docx"), "x", MODEL),
                "算不出指纹必须返回 null，调用方据此降级为「不短路」");
        assertNull(svc().fingerprint(null, "x", MODEL),
                "路径为 null 同样返回 null，不能抛异常把主流程搞死");
    }

    @Test
    void 正例_口径标识含三要素() {
        assertEquals("b1|p1|open_ai:deepseek-chat".replace("p1", ParserVersion.CODE),
                svc().versionTag("open_ai:deepseek-chat"),
                "口径标识 = 方案版本 | 解析器版本 | 模型标识，改任一项都要能看出来");
    }
}
