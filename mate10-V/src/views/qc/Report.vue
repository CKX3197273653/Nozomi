<script setup>
import { ref, reactive, onMounted } from 'vue'
import { severityMeta, SEVERITY_ORDER } from '@/utils/severity'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  getReportPage,
  getReportById,
  uploadReport,
  parseReportPreview,
  createManualReport,
  deleteReport,
  getDefectsByReportId
} from '@/api/qc'
import ReportDetailDialog from '@/components/qc/ReportDetailDialog.vue'
import RootCauseDialog from '@/components/qc/RootCauseDialog.vue'
import {useUserStore} from '@/stores/user.js'
import { uploadKnowledge } from '@/api/rag'

//身份认证
const userStore = useUserStore()
// 搜索条件
const queryParams = reactive({
  reportNo: '',
  productBatch: '',
  productionLine: '',
  productName: '',
  status: '',
  pageNum: 1,
  pageSize: 10
})

// 表格数据
const tableData = ref([])
const total = ref(0)
const loading = ref(false)

// 上传对话框
const uploadVisible = ref(false)
const uploadMode = ref('file')            // 'file' 上传文件 | 'manual' 手工填表
const uploadForm = reactive({
  reportNo: '',
  productName: '',
  productBatch: '',
  productionLine: '',
  inspector: '',
  prompt: ''
})
const uploadFile = ref(null)
const uploading = ref(false)
const parsing = ref(false)

// 手工填表：缺陷明细 + 生产参数 + 零缺陷确认
const manualDefects = ref([])
const manualParam = reactive({
  temperature: null,
  pressure: null,
  humidity: null,
  speed: null,
  operator: '',
  remark: ''
})
const noDefectConfirmed = ref(false)

// 严重程度下拉：合格不是缺陷等级，故排除 NONE
const severityOptions = SEVERITY_ORDER
    .filter(key => key !== 'NONE')
    .map(key => ({ key, ...severityMeta(key) }))

const FIELD_LABELS = {
  reportNo: '报告编号',
  productName: '产品名称',
  productBatch: '产品批次',
  productionLine: '生产线',
  inspector: '检验员'
}
// 识别结果要放进确认框的 HTML 里，值来自用户的文件 —— 必须转义
const escapeHtml = (value) => String(value ?? '').replace(/[&<>"']/g,
    (ch) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[ch]))

// 知识库文件上传
const kbUploadVisible = ref(false)
const kbUploadFile = ref(null)
const kbUploadLoading = ref(false)

const handleKbUploadClick = () => {
  kbUploadFile.value = null
  kbUploadVisible.value = true
}
const handleKbFileChange = (file) => {
  kbUploadFile.value = file.raw
}
const handleKbUploadSubmit = async () => {
  if (!kbUploadFile.value) {
    ElMessage.warning('请选择文件')
    return
  }
  kbUploadLoading.value = true
  try {
    const formData = new FormData()
    formData.append('file', kbUploadFile.value)
    await uploadKnowledge(formData)
    ElMessage.success('知识文件上传成功')
    kbUploadVisible.value = false
  } catch (error) {
    console.error('上传知识文件失败:', error)
  } finally {
    kbUploadLoading.value = false
  }
}

// 详情对话框
const detailVisible = ref(false)
const detailData = ref({})
const detailDefects = ref([])

// 根因分析对话框（结论与加载状态在组件内部）
const rootCauseVisible = ref(false)
const rootCauseId = ref(null)

//状态
const statusOptions = [
  { value: '', label: '全部' },
  { value: 'PENDING',    label: '待处理' },
  { value: 'PROCESSING', label: '分析中' },
  { value: 'COMPLETED',  label: '已完成' },
  { value: 'FAILED',     label: '分析失败' },
  { value: 'ROOT_CAUSE_COMPLETED', label: '根因完成' }
]
const statusMap = {
  PENDING: '待处理',
  PROCESSING: '分析中',
  COMPLETED: '已完成',
  FAILED: '分析失败',
  ROOT_CAUSE_COMPLETED: '根因完成',
}
const statusTagType = {
  PENDING: 'warning',
  PROCESSING: 'info',
  COMPLETED: 'success',
  FAILED: 'danger',
  ROOT_CAUSE_COMPLETED: 'success',
}



//查询报告列表
const loadData = async () => {
  loading.value = true
  try {
    const res = await getReportPage(queryParams)
    tableData.value = res.data?.records || []
    total.value = res.data?.total || 0
  } catch (error) {
    console.log('加载报告列表失败', error)
  } finally {
    loading.value = false
  }
}

// 搜索与重置
const handleSearch = () => {
  queryParams.pageNum = 1
  loadData()
}
const handleReset = () => {
  queryParams.reportNo = ''
  queryParams.productBatch = ''
  queryParams.productionLine = ''
  queryParams.productName = ''
  queryParams.status = ''
  queryParams.pageNum = 1
  loadData()
}

// 分页变化
const handleSizeChange = (size) => {
  queryParams.pageSize = size
  queryParams.pageNum = 1
  loadData()
}
const handleCurrentChange = (page) => {
  queryParams.pageNum = page
  loadData()
}

//上传报告
const handleUploadClick = () => {
  uploadMode.value = 'file'
  uploadForm.reportNo = ''
  uploadForm.productName = ''
  uploadForm.productBatch = ''
  uploadForm.productionLine = ''
  uploadForm.inspector = ''
  uploadForm.prompt = ''
  uploadFile.value = null
  manualDefects.value = []
  Object.assign(manualParam, {
    temperature: null, pressure: null, humidity: null, speed: null, operator: '', remark: ''
  })
  noDefectConfirmed.value = false
  uploadVisible.value = true
}
const handleFileChange = (file) => {
  uploadFile.value = file.raw
}

// 编号冲突提示：编号来自文档，与「是否覆盖」无关，两条分支都要提醒
const warnReportNoConflict = async (reportNo) => {
  await ElMessageBox.alert(
      `报告编号 <b>${escapeHtml(reportNo || '')}</b> 在系统中已存在（可能被归档报告占用），` +
      `直接提交会返回「报告编号已存在」。<br>请改成新编号后再提交。`,
      '编号冲突',
      { dangerouslyUseHTMLString: true, type: 'error', confirmButtonText: '我知道了' }
  )
}

// 从文件识别并回填：只覆盖识别到的字段，覆盖前把差异摆给用户看
const handleParseFill = async () => {
  if (!uploadFile.value) {
    ElMessage.warning('请先选择报告文件')
    return
  }
  parsing.value = true
  try {
    const formData = new FormData()
    formData.append('file', uploadFile.value)
    const res = await parseReportPreview(formData)
    const data = res.data || {}
    const fields = data.fields || {}
    const missing = data.missing || []

    if (Object.keys(fields).length === 0) {
      ElMessage.warning(`没有识别到字段（正文 ${data.textLength || 0} 字），请手动填写`)
      return
    }

    // 差异只在"识别到的字段"里算；识别不到的一律不碰用户已填的值
    const changes = []
    Object.entries(fields).forEach(([key, value]) => {
      const current = (uploadForm[key] || '').trim()
      if (current !== value) {
        changes.push({ key, label: FIELD_LABELS[key], from: current || '（空）', to: value })
      }
    })

    if (changes.length === 0) {
      ElMessage.info(`识别到 ${Object.keys(fields).length} 项，与当前填写一致，无需覆盖`)
      // 没差异也要提醒编号冲突：字段本来就填的是这个已存在的编号
      if (data.reportNoExists) {
        await warnReportNoConflict(fields.reportNo || uploadForm.reportNo)
      }
      return
    }

    const rows = changes
        .map(c => `<div style="margin:2px 0">${c.label}：<span style="color:#909399">${escapeHtml(c.from)}</span> → <b>${escapeHtml(c.to)}</b></div>`)
        .join('')
    const tip = missing.length
        ? `<div style="margin-top:8px;color:#e6a23c">未识别：${missing.join('、')}（保留你填的值）</div>`
        : ''
    await ElMessageBox.confirm(
        `<div>识别到 ${Object.keys(fields).length} 项，其中 ${changes.length} 项会覆盖已填内容：</div>${rows}${tip}`,
        '确认覆盖这些字段？',
        { dangerouslyUseHTMLString: true, confirmButtonText: '覆盖', cancelButtonText: '不覆盖', type: 'warning' }
    )
    changes.forEach(c => { uploadForm[c.key] = c.to })
    ElMessage.success(`已回填 ${changes.length} 项`)
    // 回填完成后再提醒编号冲突：让用户先看到字段已填好，再决定改编号
    if (data.reportNoExists) {
      await warnReportNoConflict(fields.reportNo || uploadForm.reportNo)
    }
  } catch (error) {
    if (error === 'cancel' || error === 'close') return   // 用户选了"不覆盖"，不是错误
    console.error('识别失败:', error)
  } finally {
    parsing.value = false
  }
}

// 手工填表：增删缺陷行
const addManualDefect = () => {
  manualDefects.value.push({ defectType: '', severity: '', defectPosition: '', description: '' })
}
const removeManualDefect = (index) => {
  manualDefects.value.splice(index, 1)
}

// 手工提交：无文件也能建单，创建即 COMPLETED
const handleManualSubmit = async () => {
  const required = [
    ['reportNo', '报告编号'], ['productName', '产品名称'], ['productBatch', '产品批次'],
    ['productionLine', '生产线'], ['inspector', '检验员']
  ]
  for (const [key, label] of required) {
    if (!String(uploadForm[key] || '').trim()) {
      ElMessage.warning(`请输入${label}`)
      return
    }
  }

  const defects = manualDefects.value
  if (defects.length === 0 && !noDefectConfirmed.value) {
    ElMessage.warning('0 条缺陷请先勾选「本次未发现缺陷」')
    return
  }
  for (let i = 0; i < defects.length; i++) {
    if (!String(defects[i].defectType || '').trim()) {
      ElMessage.warning(`第 ${i + 1} 条缺陷请输入类型`)
      return
    }
    if (!defects[i].severity) {
      ElMessage.warning(`第 ${i + 1} 条缺陷请选择等级`)
      return
    }
  }

  uploading.value = true
  try {
    const res = await createManualReport({
      report: {
        reportNo: uploadForm.reportNo.trim(),
        productName: uploadForm.productName.trim(),
        productBatch: uploadForm.productBatch.trim(),
        productionLine: uploadForm.productionLine.trim(),
        inspector: uploadForm.inspector.trim()
      },
      defects: defects.map(d => ({
        defectType: d.defectType,
        severity: d.severity,
        defectPosition: d.defectPosition,
        description: d.description
      })),
      param: { ...manualParam },
      noDefectConfirmed: noDefectConfirmed.value
    })
    const info = res.data || {}
    ElMessage.success(
        `提交成功：${info.severityLevel || '-'}（规则 ${info.ruleCode || '-'}，缺陷 ${info.defectCount ?? 0} 条）`
    )
    uploadVisible.value = false
    loadData()
  } catch (error) {
    console.error('手工提交失败:', error)
  } finally {
    uploading.value = false
  }
}
const handleUploadSubmit = async () => {
  if (!uploadForm.reportNo)      { ElMessage.warning('请输入报告编号'); return }
  if (!uploadForm.productName)   { ElMessage.warning('请输入产品名称'); return }
  if (!uploadForm.productBatch)  { ElMessage.warning('请输入产品批次'); return }
  if (!uploadForm.productionLine){ ElMessage.warning('请输入生产线'); return }
  if (!uploadForm.inspector)     { ElMessage.warning('请输入检验员'); return }
  if (!uploadFile.value)         { ElMessage.warning('请选择报告文件'); return }

  uploading.value = true
  try {
    const formData = new FormData()
    formData.append('file', uploadFile.value)
    formData.append('reportNo', uploadForm.reportNo)
    formData.append('productName', uploadForm.productName)
    formData.append('productBatch', uploadForm.productBatch)
    formData.append('productionLine', uploadForm.productionLine)
    formData.append('inspector', uploadForm.inspector)
    if (uploadForm.prompt) {
      formData.append('prompt', uploadForm.prompt)
    }
    await uploadReport(formData)
    ElMessage.success('上传成功，AI 分析中...')
    uploadVisible.value = false
    loadData()
  } catch (error) {
    console.error('上传失败:', error)
  } finally {
    uploading.value = false
  }
}

// 查看详情
const handleView = async (row) => {
  try {
    const [reportRes, defectsRes] = await Promise.all([
      getReportById(row.id),
      getDefectsByReportId(row.id)
    ])
    detailData.value = reportRes.data || {}
    detailDefects.value = defectsRes.data || []
    detailVisible.value = true
  } catch (error) {
    console.error('加载详情失败', error)
  }
}

// 根因分析：弹窗自己读档案；归档单的只读版在归档页
const handleRootCause = (row) => {
  rootCauseId.value = row.id
  rootCauseVisible.value = true
}

// 归档：软删除，编号仍被占用（可恢复）
const handleArchive = (row) => {
  ElMessageBox.confirm(
      `将归档报告「${row.reportNo || row.id}」。\n归档后列表不再显示，编号仍被占用；如需复用该编号，请到「报告归档」页彻底删除它。`,
      '归档确认',
      { confirmButtonText: '归档', cancelButtonText: '取消', type: 'warning' }
  ).then(async () => {
    try {
      await deleteReport(row.id)
      ElMessage.success('已归档')
      loadData()
    } catch (error) {
      console.error('归档失败', error)
    }
  }).catch(() => {})
}

// 初始化加载
onMounted(loadData)
</script>

<template>
  <div class="report-page">
    <!--页面标题-->
    <div class="page-header">
      <h2>报告管理</h2>
      <p class="page-desc">管理质检报告</p>
    </div>

    <!--搜索栏-->
    <div class="search-bar">
      <el-input
          v-model="queryParams.reportNo"
          placeholder="报告编号"
          style="width: 160px"
          clearable
          @keyup.enter="handleSearch"
      />
      <el-input
          v-model="queryParams.productBatch"
          placeholder="批次号"
          style="width: 160px"
          clearable
          @keyup.enter="handleSearch"
      />
      <el-input
          v-model="queryParams.productionLine"
          placeholder="生产线"
          style="width: 160px"
          clearable
          @keyup.enter="handleSearch"
      />
      <el-input
          v-model="queryParams.productName"
          placeholder="产品名称"
          style="width: 160px"
          clearable
          @keyup.enter="handleSearch"
      />
      <el-select
          v-model="queryParams.status"
          placeholder="状态"
          style="width: 140px"
          clearable
      >
        <el-option
            v-for="item in statusOptions"
            :key="item.value"
            :label="item.label"
            :value="item.value"
        />
      </el-select>
      <el-button type="primary" @click="handleSearch">查询</el-button>
      <el-button @click="handleReset">重置</el-button>
      <el-button type="success" @click="handleUploadClick">
        <el-icon><Upload /></el-icon> 上传报告
      </el-button>
      <!-- 全局操作放在工具栏: 它影响整个知识库, 与某一行报告无关 -->
      <el-button
          v-if="userStore.isAdmin"
          :loading="kbUploadLoading"
          @click="handleKbUploadClick"
          style="color: darkgreen"
      >
        <el-icon><DocumentAdd /></el-icon> 上传知识
      </el-button>
    </div>

    <!-- 表格 -->
    <div class="table-container">
      <el-table
          v-loading="loading"
          :data="tableData"
          style="width: 100%"
          class="dark-table"
      >
        <el-table-column prop="reportNo"       label="报告编号" min-width="150" />
        <el-table-column prop="productName"    label="产品名称" min-width="140" />
        <el-table-column prop="productBatch"   label="批次号"   min-width="130" />
        <el-table-column prop="productionLine" label="生产线"   min-width="130" />
        <el-table-column prop="status" label="流程状态" min-width="110">
          <template #default="{ row }">
            <el-tag :type="statusTagType[row.status] || 'info'" size="small">
              {{ statusMap[row.status] || row.status }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="质量级别" width="110" align="center">
          <template #default="{ row }">
            <el-tag :type="severityMeta(row.severityLevel).type"
                    :effect="severityMeta(row.severityLevel).effect" size="small">
              {{ severityMeta(row.severityLevel).text }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="totalDefects"  label="缺陷数" width="90" align="center" />
        <el-table-column prop="createTime"    label="创建时间" min-width="160" align="center" />
        <el-table-column label="操作" :width="userStore.isAdmin ? 320 : 200" fixed="right" align="center">
          <template #default="{ row }">
            <el-button size="small" @click="handleView(row)">查看</el-button>
            <el-button size="small" type="warning" @click="handleRootCause(row)">
              根因分析
            </el-button>

            <el-button
                size="small"
                @click="handleArchive(row)"
                v-if="userStore.isAdmin"
            >归档</el-button>
            <el-button
                size="small"
                type="danger"
                @click="handlePurge(row)"
                v-if="userStore.isAdmin"
            >彻底删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <!-- 分页 -->
    <div class="pagination">
      <el-pagination
          v-model:current-page="queryParams.pageNum"
          v-model:page-size="queryParams.pageSize"
          :page-sizes="[10, 20, 50, 100]"
          :total="total"
          layout="total, sizes, prev, pager, next, jumper"
          background
          @size-change="handleSizeChange"
          @current-change="handleCurrentChange"
      />
    </div>

    <!-- 新增报告对话框：上传文件 / 手工填表 -->
    <el-dialog v-model="uploadVisible" title="新增质检报告" width="700px" top="6vh">
      <el-radio-group v-model="uploadMode" style="margin-bottom: 16px">
        <el-radio-button value="file">上传文件</el-radio-button>
        <el-radio-button value="manual">手工填表</el-radio-button>
      </el-radio-group>

      <el-form :model="uploadForm" label-width="90px">
        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="报告编号">
              <el-input v-model="uploadForm.reportNo" placeholder="如 R20260809003" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="产品名称">
              <el-input v-model="uploadForm.productName" placeholder="请输入产品名称" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="产品批次">
              <el-input v-model="uploadForm.productBatch" placeholder="请输入产品批次" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="生产线">
              <el-input v-model="uploadForm.productionLine" placeholder="请输入生产线" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="检验员">
              <el-input v-model="uploadForm.inspector" placeholder="请输入检验员" />
            </el-form-item>
          </el-col>
        </el-row>

        <!-- 模式一：上传文件（AI 异步分析） -->
        <template v-if="uploadMode === 'file'">
          <el-form-item label="报告文件">
            <div class="file-row">
              <el-upload
                  :auto-upload="false"
                  :limit="1"
                  :on-change="handleFileChange"
                  accept=".pdf,.jpg,.jpeg,.png,.gif,.bmp,.doc,.docx,.xls,.xlsx"
              >
                <el-button type="primary">选择文件</el-button>
                <template #tip>
                  <div class="el-upload__tip">支持 pdf / 图片 / word / excel，单个文件</div>
                </template>
              </el-upload>
              <el-button :loading="parsing" :disabled="!uploadFile" @click="handleParseFill">
                从文件识别并填充
              </el-button>
            </div>
          </el-form-item>
          <el-form-item label="AI 提示词">
            <el-input
                v-model="uploadForm.prompt"
                type="textarea"
                :rows="2"
                placeholder="可选：自定义 AI 缺陷分析要求"
            />
          </el-form-item>
        </template>

        <!-- 模式二：手工填表（无文件，创建即完成） -->
        <template v-else>
          <el-divider content-position="left">缺陷明细（可不填）</el-divider>
          <div v-for="(row, index) in manualDefects" :key="index" class="manual-defect-row">
            <el-input v-model="row.defectType" placeholder="缺陷类型，如 划痕" style="width: 150px" />
            <el-select v-model="row.severity" placeholder="等级" style="width: 110px">
              <el-option v-for="opt in severityOptions" :key="opt.key" :label="opt.text" :value="opt.text" />
            </el-select>
            <el-input v-model="row.defectPosition" placeholder="部位" style="width: 110px" />
            <el-input v-model="row.description" placeholder="描述" class="grow" />
            <el-button link type="danger" @click="removeManualDefect(index)">删除</el-button>
          </div>
          <el-button link type="primary" @click="addManualDefect">+ 添加一条缺陷</el-button>

          <el-alert
              v-if="manualDefects.length === 0"
              type="warning"
              :closable="false"
              show-icon
              title="0 条缺陷提交前必须确认「本次未发现缺陷」"
              style="margin-top: 12px"
          >
            <el-checkbox v-model="noDefectConfirmed">
              本次未发现缺陷（检验已做，确实无缺陷）
            </el-checkbox>
          </el-alert>

          <el-divider content-position="left">生产参数（可不填）</el-divider>
          <el-row :gutter="12">
            <el-col :span="12">
              <el-form-item label="温度" label-width="64px">
                <el-input-number v-model="manualParam.temperature" :controls="false" style="width: 100%" />
              </el-form-item>
            </el-col>
            <el-col :span="12">
              <el-form-item label="压力" label-width="64px">
                <el-input-number v-model="manualParam.pressure" :controls="false" style="width: 100%" />
              </el-form-item>
            </el-col>
            <el-col :span="12">
              <el-form-item label="湿度" label-width="64px">
                <el-input-number v-model="manualParam.humidity" :controls="false" style="width: 100%" />
              </el-form-item>
            </el-col>
            <el-col :span="12">
              <el-form-item label="速度" label-width="64px">
                <el-input-number v-model="manualParam.speed" :controls="false" style="width: 100%" />
              </el-form-item>
            </el-col>
            <el-col :span="12">
              <el-form-item label="操作员" label-width="64px">
                <el-input v-model="manualParam.operator" placeholder="生产操作员" />
              </el-form-item>
            </el-col>
            <el-col :span="24">
              <el-form-item label="备注" label-width="64px">
                <el-input v-model="manualParam.remark" type="textarea" :rows="2" placeholder="可选" />
              </el-form-item>
            </el-col>
          </el-row>
        </template>
      </el-form>

      <template #footer>
        <el-button @click="uploadVisible = false">取消</el-button>
        <el-button
            v-if="uploadMode === 'file'"
            type="primary"
            :loading="uploading"
            @click="handleUploadSubmit"
        >
          确认上传
        </el-button>
        <el-button v-else type="primary" :loading="uploading" @click="handleManualSubmit">
          提交报告
        </el-button>
      </template>
    </el-dialog>

    <!-- 知识库文件上传对话框 -->
    <el-dialog v-model="kbUploadVisible" title="上传知识文件" width="500px">
      <el-upload
          :auto-upload="false"
          :limit="1"
          :on-change="handleKbFileChange"
          accept=".txt,.pdf,.doc,.docx,.md"
          drag
      >
        <el-icon class="el-icon--upload"><UploadFilled /></el-icon>
        <div class="el-upload__text">
          将文件拖到此处,或<em>点击上传</em>
        </div>
        <template #tip>
          <div class="el-upload__tip">
            支持 txt/pdf/doc/docx/md 格式
          </div>
        </template>
      </el-upload>
      <template #footer>
        <el-button @click="kbUploadVisible = false">取消</el-button>
        <el-button type="primary" :loading="kbUploadLoading" @click="handleKbUploadSubmit">
          确认上传
        </el-button>
      </template>
    </el-dialog>

    <ReportDetailDialog
        v-model="detailVisible"
        :report="detailData"
        :defects="detailDefects"
    />
    <RootCauseDialog
        v-model="rootCauseVisible"
        :report-id="rootCauseId"
        @analyzed="loadData"
    />
  </div>
</template>

<style scoped>
.report-page {
  color: #e0e0e0;
}

/* 上传弹窗：文件行 / 手工缺陷行 */
.file-row {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  flex-wrap: wrap;
}
.manual-defect-row {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 8px;
  flex-wrap: wrap;
}
.manual-defect-row .grow {
  flex: 1;
  min-width: 140px;
}

/* 页面标题 */
.page-header {
  margin-bottom: 24px;
}
.page-header h2 {
  font-size: 22px;
  font-weight: 600;
  color: #4a9eff;
  margin: 0 0 8px 0;
}
.page-desc {
  font-size: 13px;
  color: #a0a0a0;
  margin: 0;
}

/* 搜索栏 */
.search-bar {
  display: flex;
  gap: 12px;
  align-items: center;
  margin-bottom: 20px;
  flex-wrap: wrap;
}

/* 表格容器 */
.table-container {
  background: rgba(255, 255, 255, 0.03);
  border: 1px solid rgba(255, 255, 255, 0.08);
  border-radius: 12px;
  padding: 20px;
}

/* 分页 */
.pagination {
  margin-top: 20px;
  display: flex;
  justify-content: flex-end;
}

/* 深色主题表格：透明的表身*/
.dark-table {
  background: transparent !important;
  color: #e3eeea !important;
}
:deep(.dark-table) {
  --el-table-bg-color: transparent;
  --el-table-tr-bg-color: transparent;
  --el-table-border-color: rgba(255, 255, 255, 0.08);
  --el-table-row-hover-bg-color: rgba(0, 200, 155, 0.08);
}
:deep(.dark-table .el-table__inner-wrapper) {
  background: transparent;
}
:deep(.dark-table th.el-table__cell) {
  color: #d9f6ec !important;
  font-weight: 600;
  border-bottom: 1px solid rgba(0, 200, 155, 0.24) !important;
}
:deep(.dark-table td.el-table__cell) {
  border-bottom: 1px solid rgba(255, 255, 255, 0.08) !important;
}
:deep(.dark-table tr:hover > td.el-table__cell) {
  background: rgba(0, 200, 155, 0.08) !important;
}
:deep(.dark-table .el-table__empty-text) {
  color: #99aaa4;
}

/* 深色主题分页器 */
:deep(.el-pagination) {
  --el-pagination-bg-color: transparent;
  --el-pagination-text-color: #e0e0e0;
  --el-pagination-button-color: #e0e0e0;
  --el-pagination-hover-color: #00c49a;
}
/* 深色主题对话框 */
:deep(.el-dialog) {
  background: #1a1f3a !important;
  border: 1px solid rgba(255, 255, 255, 0.1);
}
:deep(.el-dialog__title) {
  color: #e0e0e0 !important;
}
:deep(.el-dialog__body) {
  color: #e0e0e0 !important;
}
:deep(.el-descriptions__label) {
  color: #a0a0a0 !important;
  background: rgba(255, 255, 255, 0.03) !important;
}
:deep(.el-descriptions__content) {
  color: #e0e0e0 !important;
}
:deep(.el-form-item__label) {
  color: #e0e0e0 !important;
}
:deep(.el-upload__tip) {
  color: #a0a0a0 !important;
}
</style>
