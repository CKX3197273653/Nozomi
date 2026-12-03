<script setup>
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { exportReportPdf } from '@/api/qc'
import { severityMeta } from '@/utils/severity'

const visible = defineModel({ type: Boolean, default: false })

const props = defineProps({
  report: { type: Object, default: () => ({}) },
  defects: { type: Array, default: () => [] }
})

const exporting = ref(false)

// 源文件名：fileUrl 可能是 /files/x.pdf 或 uploads/qc/x.pdf，取最后一段并去掉 query
const sourceFileName = computed(() => {
  const u = props.report?.fileUrl
  if (!u) return ''
  const clean = String(u).split('?')[0]
  return clean.split('/').pop() || clean
})

// 只有「本来有附件、但实体文件已不在」才算失效。
// 注意 fileUrl 为空时后端 attachmentExists 同样返回 false，所以必须先判 fileUrl，
// 否则手工建单（压根没附件）会被误报成「文件已删除」。
const sourceMissing = computed(() =>
  !!props.report?.fileUrl && props.report?.fileExists === false
)

const onExportPdf = async () => {
  const no = props.report?.reportNo
  if (!no) { ElMessage.warning('缺少报告编号'); return }
  exporting.value = true
  try {
    await exportReportPdf(no)
  } catch (e) {
    ElMessage.error(e.message || '导出失败')
  } finally {
    exporting.value = false
  }
}

const STATUS_MAP = {
  PENDING: '待处理',
  PROCESSING: '分析中',
  COMPLETED: '已完成',
  FAILED: '分析失败',
  ROOT_CAUSE_COMPLETED: '根因完成'
}
const STATUS_TAG = {
  PENDING: 'warning',
  PROCESSING: 'info',
  COMPLETED: 'success',
  FAILED: 'danger',
  ROOT_CAUSE_COMPLETED: 'success'
}

</script>

<template>
  <el-dialog v-model="visible" width="720px">
    <template #header>
      <div class="dd-header">
        <span class="dd-title">报告详情</span>
        <el-button type="primary" size="small"
                   :loading="exporting" @click="onExportPdf">
          导出 PDF
        </el-button>
      </div>
    </template>
    <el-descriptions :column="2" border>
      <el-descriptions-item label="报告编号">{{ report.reportNo }}</el-descriptions-item>
      <el-descriptions-item label="产品名称">{{ report.productName }}</el-descriptions-item>
      <el-descriptions-item label="批次号">{{ report.productBatch }}</el-descriptions-item>
      <el-descriptions-item label="生产线">{{ report.productionLine }}</el-descriptions-item>
      <el-descriptions-item label="检验员">{{ report.inspector }}</el-descriptions-item>
      <el-descriptions-item label="文件类型">{{ report.fileType }}</el-descriptions-item>
      <el-descriptions-item label="源文件">
        <template v-if="!report.fileUrl">
          <span class="file-none">-</span>
        </template>
        <template v-else-if="sourceMissing">
          <span class="file-missing">{{ sourceFileName }}（文件已删除，无法再解析）</span>
        </template>
        <template v-else>
          {{ sourceFileName }}<span class="file-ok">已上传</span>
        </template>
      </el-descriptions-item>
      <el-descriptions-item label="状态">
        <el-tag :type="STATUS_TAG[report.status] || 'info'" size="small">
          {{ STATUS_MAP[report.status] || report.status }}
        </el-tag>
      </el-descriptions-item>
      <el-descriptions-item label="级别">
        <el-tag :type="severityMeta(report.severityLevel).type"
                :effect="severityMeta(report.severityLevel).effect" size="small">
          {{ severityMeta(report.severityLevel).text }}
        </el-tag>
      </el-descriptions-item>
      <el-descriptions-item label="缺陷数">{{ report.totalDefects }}</el-descriptions-item>
      <el-descriptions-item label="创建时间">{{ report.createTime }}</el-descriptions-item>
      <template v-if="report.deleted === 1">
        <el-descriptions-item label="归档人">
          {{ report.archivedByName || '-' }}
        </el-descriptions-item>
        <el-descriptions-item label="归档时间">{{ report.archiveTime || '-' }}</el-descriptions-item>
      </template>
    </el-descriptions>

    <div class="detail-section-title">缺陷列表</div>
    <el-table :data="defects" class="dark-table" size="small" max-height="300">
      <el-table-column prop="defectType"     label="缺陷类型" width="120" />
      <el-table-column prop="defectPosition" label="位置" width="110" />
      <el-table-column label="严重程度" width="100">
        <template #default="{ row }">
          <el-tag :type="severityMeta(row.severity).type"
                  :effect="severityMeta(row.severity).effect" size="small">
            {{ severityMeta(row.severity).text }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="description" label="描述" show-overflow-tooltip />
      <el-table-column label="置信度" width="90" align="center">
        <template #default="{ row }">
          {{ row.confidence != null ? row.confidence + '%' : '-' }}
        </template>
      </el-table-column>
      <el-table-column label="是否确认" width="90" align="center">
        <template #default="{ row }">
          <el-tag :type="row.isConfirmed === 1 ? 'success' : 'info'" size="small">
            {{ row.isConfirmed === 1 ? '已确认' : '未确认' }}
          </el-tag>
        </template>
      </el-table-column>
    </el-table>
  </el-dialog>
</template>

<style scoped>
.detail-section-title {
  margin: 20px 0 12px;
  font-size: 15px;
  font-weight: 600;
  color: #7fe8c8;
}
.dd-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding-right: 28px;   /* 给右上角 × 留位,否则按钮会被压住 */
}
.dd-title {
  font-size: 16px;
  font-weight: 600;
  color: #fff;
}
/* 源文件三态：正常=正文色 + 灰绿灯「已上传」；失效=灰；没有附件=灰短横 */
.file-ok {
  margin-left: 8px;
  font-size: 12px;
  color: #7fe8c8;
}
.file-missing {
  color: #8a8f98;
}
.file-none {
  color: #8a8f98;
}
</style>