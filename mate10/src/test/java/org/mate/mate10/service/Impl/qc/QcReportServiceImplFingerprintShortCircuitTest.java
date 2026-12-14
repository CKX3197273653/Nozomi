package org.mate.mate10.service.Impl.qc;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mate.mate10.config.ChatModelFactory;
import org.mate.mate10.entity.qc.QcReport;
import org.mate.mate10.mapper.qc.QcReportMapper;
import org.mate.mate10.service.AnalyzeModelTagSource;
import org.mate.mate10.service.FileParseService;
import org.mate.mate10.service.InputFingerprintService;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 输入指纹短路的分支判定。
 *
 * <p><b>核心技巧：哨兵异常</b>。让 {@code fileParseService.parseFileContent} 抛一个带
 * 标记串的 {@link RuntimeException} —— 它位于短路块<b>后面</b>的管线里，因此：
 * <ul>
 *   <li>短路命中 → 永远走不到它 → 断言「没抛哨兵」= 确实短路了</li>
 *   <li>短路未命中 → 必然走到它 → 断言「抛了哨兵」= 确实进入分析了</li>
 * </ul>
 * 比「真发 Kafka 消息 + 真调 ollama」快几千倍，而且不碰任何业务数据。
 *
 * <p><b>为什么类上是 LENIENT</b>：同一套 stub（报告 / 状态机）服务多条正反用例，
 * 严格的 STRICT_STUBS 会把「本用例没走到的 stub」当错误。
 * 行为断言一律靠显式 {@code verify(...)}，不靠 stub 有没有被消费。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class QcReportServiceImplFingerprintShortCircuitTest {

    private static final Long REPORT_ID = 53L;
    private static final String MODEL_TAG = "ollama:deepseek-r1:latest";
    private static final String SENTINEL = "SENTINEL-已进入分析管线";

    @Mock
    private QcReportMapper qcReportMapper;
    @Mock
    private FileParseService fileParseService;
    @Mock
    private InputFingerprintService inputFingerprintService;
    @Mock
    private AnalyzeModelTagSource modelTagSource;
    @Mock
    private QcReportStatusMachine statusMachine;
    @Mock
    private ChatModelFactory chatModelFactory;

    private QcReportServiceImpl service;
    private Path probeFile;
    private String probeUrl;

    @BeforeEach
    void setUp() throws Exception {
        service = new QcReportServiceImpl();
        ReflectionTestUtils.setField(service, "qcReportMapper", qcReportMapper);
        ReflectionTestUtils.setField(service, "fileParseService", fileParseService);
        ReflectionTestUtils.setField(service, "inputFingerprintService", inputFingerprintService);
        ReflectionTestUtils.setField(service, "modelTagSource", modelTagSource);
        ReflectionTestUtils.setField(service, "statusMachine", statusMachine);
        ReflectionTestUtils.setField(service, "chatModelFactory", chatModelFactory);
        ReflectionTestUtils.setField(service, "objectMapper", new ObjectMapper());

        // AttachmentResolver 只认 uploads/ 下的真实普通文件，而 uploads/ 在 .gitignore 里
        // （git 跟踪 0 个文件）—— 所以测试必须自己造、自己删，不能借用仓库里的 docx
        Path dir = Path.of("uploads", "qc");
        Files.createDirectories(dir);
        probeFile = Files.createTempFile(dir, "__fp_probe_", ".docx");
        Files.writeString(probeFile, "probe-bytes");
        probeUrl = "uploads/qc/" + probeFile.getFileName();
    }

    @AfterEach
    void tearDown() throws Exception {
        Files.deleteIfExists(probeFile);
    }

    // ---------- 夹具 ----------

    private void givenReport(String status, String storedFingerprint) {
        QcReport r = new QcReport();
        r.setId(REPORT_ID);
        r.setStatus(status);
        r.setInputFingerprint(storedFingerprint);
        when(qcReportMapper.selectById(REPORT_ID)).thenReturn(r);
        when(statusMachine.transition(anyLong(), anyString())).thenReturn(true);
    }

    /** 让分析管线的第一站就炸：只要代码往下走一步，就必然拿到这个哨兵 */
    private void givenPipelineThrowsSentinel() {
        doThrow(new RuntimeException(SENTINEL))
                .when(fileParseService).parseFileContent(anyString(), anyString());
    }

    private RuntimeException actExpectingDepth(boolean force) {
        return assertThrows(RuntimeException.class,
                () -> service.processAnalyzeTask(REPORT_ID, probeUrl, "WORD", null, force),
                "这个用例预期【不短路】，应该走进分析管线并撞上哨兵");
    }

    // ---------- 正反成对 ----------

    @Test
    @DisplayName("正例_指纹命中_必须短路_不碰状态机不读文件不调模型")
    void 正例_指纹命中时短路() {
        givenReport("COMPLETED", "FP_HIT");
        when(modelTagSource.tag()).thenReturn(MODEL_TAG);
        when(inputFingerprintService.fingerprint(any(Path.class), anyString(), anyString()))
                .thenReturn("FP_HIT");
        givenPipelineThrowsSentinel();   // 真进了管线就会抛出，用它证明「没进去」

        assertDoesNotThrow(() -> service.processAnalyzeTask(REPORT_ID, probeUrl, "WORD", null, false),
                "指纹一致时必须直接返回，不能抛哨兵");

        verify(inputFingerprintService).fingerprint(any(Path.class), anyString(), anyString());
        verify(statusMachine, never()).transition(anyLong(), anyString());   // 状态不许被推进
        verify(fileParseService, never()).parseFileContent(anyString(), anyString());
        verify(chatModelFactory, never()).getChatModel();                    // 一次模型都不许调
    }

    @Test
    @DisplayName("反例_指纹不同_必须进入分析管线并先置PROCESSING")
    void 反例_指纹不同则继续分析() {
        givenReport("COMPLETED", "FP_OLD");
        when(modelTagSource.tag()).thenReturn(MODEL_TAG);
        when(inputFingerprintService.fingerprint(any(Path.class), anyString(), anyString()))
                .thenReturn("FP_NEW");     // 文件/prompt/模型任一变了 → 指纹变 → 不能短路
        givenPipelineThrowsSentinel();

        RuntimeException ex = actExpectingDepth(false);
        assertEquals(SENTINEL, ex.getMessage(), "哨兵必须原样抛回（不被包成别的异常）");

        verify(statusMachine).transition(REPORT_ID, "PROCESSING");
        verify(fileParseService).parseFileContent(anyString(), anyString());
    }

    @Test
    @DisplayName("正例_force为true_强制重算且连指纹都不算")
    void 正例_force强制重算() {
        givenReport("COMPLETED", "FP_HIT");   // 库里指纹其实是能命中的
        givenPipelineThrowsSentinel();

        actExpectingDepth(true);

        // force 的语义是「别浪费 IO 算指纹」，而不是「算完再忽略」
        // 用 any() 而不是 anyString()：anyString() 不匹配 null，而变异后 tag() 会返回 null，
        // 那样 never() 会「因为 matcher 对不上」而假绿（变异验证时实测踩到）
        verify(inputFingerprintService, never()).fingerprint(any(), any(), any());
        verify(modelTagSource, never()).tag();
        verify(statusMachine).transition(REPORT_ID, "PROCESSING");
    }

    @Test
    @DisplayName("反例_状态非终态_PENDING_不许短路")
    void 反例_非终态不短路() {
        givenReport("PENDING", "FP_HIT");     // 指纹能命中，但状态没跑完
        givenPipelineThrowsSentinel();

        actExpectingDepth(false);

        // 用 any() 而不是 anyString()：anyString() 不匹配 null，而变异后 tag() 会返回 null，
        // 那样 never() 会「因为 matcher 对不上」而假绿（变异验证时实测踩到）
        verify(inputFingerprintService, never()).fingerprint(any(), any(), any());
        verify(modelTagSource, never()).tag();          // 非终态时连模型口径都不该去问
        verify(statusMachine).transition(REPORT_ID, "PROCESSING");
    }

    @Test
    @DisplayName("反例_库里没有指纹_不许短路")
    void 反例_无指纹不短路() {
        givenReport("COMPLETED", null);       // 首次分析 / 历史数据：三列全 NULL
        givenPipelineThrowsSentinel();

        actExpectingDepth(false);

        // 用 any() 而不是 anyString()：anyString() 不匹配 null，而变异后 tag() 会返回 null，
        // 那样 never() 会「因为 matcher 对不上」而假绿（变异验证时实测踩到）
        verify(inputFingerprintService, never()).fingerprint(any(), any(), any());
        verify(modelTagSource, never()).tag();          // 没有可比的指纹，不该白算一遍
        verify(statusMachine).transition(REPORT_ID, "PROCESSING");
    }

    @Test
    @DisplayName("正例_旧消息没有force字段_按false处理仍可短路")
    void 正例_旧消息缺force字段() {
        givenReport("COMPLETED", "FP_HIT");
        when(modelTagSource.tag()).thenReturn(MODEL_TAG);
        when(inputFingerprintService.fingerprint(any(Path.class), anyString(), anyString()))
                .thenReturn("FP_HIT");
        givenPipelineThrowsSentinel();

        // 本次改动之前发出的消息就是这个形状：没有 "force"
        String legacy = "{\"reportId\":53,\"fileUrl\":\"" + probeUrl + "\",\"fileType\":\"WORD\"}";

        assertDoesNotThrow(() -> service.consumeAnalyzeTask(legacy),
                "缺 force 必须降级为 false（保守：宁可短路也不重复烧 AI）");

        verify(statusMachine, never()).transition(anyLong(), anyString());
        verify(fileParseService, never()).parseFileContent(anyString(), anyString());
    }
}
