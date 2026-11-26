<script setup>
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  getArchivedPage,
  getArchivedById,
  getDefectsByReportId,
  unarchiveReport,
  purgeReport
} from '@/api/qc'
import { severityMeta } from '@/utils/severity'
import ReportDetailDialog from '@/components/qc/ReportDetailDialog.vue'
import RootCauseDialog from '@/components/qc/RootCauseDialog.vue'

const loading = ref(false)
const tableData = ref([])
const total = ref(0)
const query = reactive({
  reportNo: '',
  productName: '',
  pageNum: 1,
  pageSize: 10
})

const detailVisible = ref(false)
const detailData = ref({})
const detailDefects = ref([])

const rootCauseVisible = ref(false)
const rootCauseId = ref(null)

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

const loadData = async () => {
  loading.value = true
  try {
    const res = await getArchivedPage(query)
    tableData.value = res.data?.records || []
    total.value = res.data?.total || 0
  } catch (error) {
    console.log('加载归档列表失败', error)
  } finally {
    loading.value = false
  }
}

const handleSearch = () => {
  query.pageNum = 1
  loadData()
}
const handleReset = () => {
  query.reportNo = ''
  query.productName = ''
  query.pageNum = 1
  loadData()
}
const handleSizeChange = (size) => {
  query.pageSize = size
  query.pageNum = 1
  loadData()
}
const handleCurrentChange = (page) => {
  query.pageNum = page
  loadData()
}

// 归档单详情走 ADMIN 专用接口（selectById 会被 @TableLogic 挡掉）
const handleView = async (row) => {
  try {
    const [reportRes, defectsRes] = await Promise.all([
      getArchivedById(row.id),
      getDefectsByReportId(row.id)
    ])
    detailData.value = reportRes.data || {}
    detailDefects.value = defectsRes.data || []
    detailVisible.value = true
  } catch (error) {
    console.error('加载归档详情失败', error)
  }
}

const handleRootCause = (row) => {
  rootCauseId.value = row.id
  rootCauseVisible.value = true
}

// 恢复：编号仍在占用中，所以不会撞号
const handleRestore = (row) => {
  ElMessageBox.confirm(
      `确认恢复报告「${row.reportNo || row.id}」？恢复后会重新出现在报告列表里。`,
      '恢复确认',
      { confirmButtonText: '恢复', cancelButtonText: '取消', type: 'info' }
  ).then(async () => {
    try {
      await unarchiveReport(row.id)
      ElMessage.success('已恢复')
      loadData()
    } catch (error) {
      console.error('恢复失败', error)
    }
  }).catch(() => {})
}

// 彻底删除：不可逆，必须手打编号确认（只有物理删除才释放编号）
const handlePurge = async (row) => {
  const expect = String(row.reportNo || row.id).trim()
  let input = ''
  try {
    const res = await ElMessageBox.prompt(
        `将永久删除报告「${expect}」。\n报告行、缺陷、生产参数、附件文件会一并删除，不可恢复。\n请输入该报告编号以确认：`,
        '彻底删除确认',
        {
          confirmButtonText: '确认彻底删除',
          cancelButtonText: '取消',
          type: 'warning',
          inputPlaceholder: expect,
          inputValidator: (v) =>
              String(v || '').trim() === expect || '编号不一致，已取消这次操作'
        }
    )
    input = res.value
  } catch (e) {
    return
  }
  if (String(input).trim() !== expect) return
  try {
    await purgeReport(row.id)
    ElMessage.success(`报告「${expect}」已彻底删除，编号已释放`)
    loadData()
  } catch (error) {
    console.error('彻底删除失败', error)
  }
}

onMounted(loadData)
</script>

<template>
  <div class="archive-page">
    <div class="page-header">
      <h2>报告归档</h2>
      <p class="page-desc">
        归档报告不出现在报告列表，编号仍被占用；恢复后重新可用，彻底删除后编号释放
      </p>
    </div>

    <div class="search-bar">
      <el-input
          v-model="query.reportNo"
          placeholder="报告编号"
          style="width: 160px"
          clearable
          @keyup.enter="handleSearch"
      />
      <el-input
          v-model="query.productName"
          placeholder="产品名称"
          style="width: 160px"
          clearable
          @keyup.enter="handleSearch"
      />
      <el-button type="primary" @click="handleSearch">查询</el-button>
      <el-button @click="handleReset">重置</el-button>
    </div>

    <div class="table-container">
      <el-table
          v-loading="loading"
          :data="tableData"
          style="width: 100%"
          class="dark-table"
          empty-text="暂无归档报告"
      >
        <el-table-column prop="reportNo"     label="报告编号" min-width="150" />
        <el-table-column prop="productName"  label="产品名称" min-width="130" />
        <el-table-column prop="productBatch" label="批次号"   min-width="120" />
        <el-table-column prop="status" label="流程状态" min-width="100">
          <template #default="{ row }">
            <el-tag :type="STATUS_TAG[row.status] || 'info'" size="small">
              {{ STATUS_MAP[row.status] || row.status }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="质量级别" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="severityMeta(row.severityLevel).type"
                    :effect="severityMeta(row.severityLevel).effect" size="small">
              {{ severityMeta(row.severityLevel).text }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="archiveTime" label="归档时间" min-width="150" align="center" />
        <el-table-column label="操作" width="300" fixed="right" align="center">
          <template #default="{ row }">
            <el-button size="small" @click="handleView(row)">查看</el-button>
            <el-button size="small" type="warning" @click="handleRootCause(row)">根因分析</el-button>
            <el-button size="small" type="success" @click="handleRestore(row)">恢复</el-button>
            <el-button size="small" type="danger" @click="handlePurge(row)">彻底删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <div class="pagination">
      <el-pagination
          v-model:current-page="query.pageNum"
          v-model:page-size="query.pageSize"
          :page-sizes="[10, 20, 50, 100]"
          :total="total"
          layout="total, sizes, prev, pager, next, jumper"
          background
          @size-change="handleSizeChange"
          @current-change="handleCurrentChange"
      />
    </div>

    <ReportDetailDialog
        v-model="detailVisible"
        :report="detailData"
        :defects="detailDefects"
    />
    <RootCauseDialog
        v-model="rootCauseVisible"
        :report-id="rootCauseId"
        readonly
    />
  </div>
</template>

<style scoped>
.archive-page {
  color: #e0e0e0;
}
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
.search-bar {
  display: flex;
  gap: 12px;
  align-items: center;
  margin-bottom: 20px;
  flex-wrap: wrap;
}
.table-container {
  background: rgba(255, 255, 255, 0.03);
  border: 1px solid rgba(255, 255, 255, 0.08);
  border-radius: 12px;
  padding: 20px;
}
.pagination {
  margin-top: 20px;
  display: flex;
  justify-content: flex-end;
}
</style>