<script setup>
import { ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { getRootCause, triggerRootCause } from '@/api/qc'

const props = defineProps({
  reportId: { type: [Number, String], default: null },
  // 归档单只读档案：footer 不给分析按钮，代码里也没有触发 AI 的路径
  readonly: { type: Boolean, default: false }
})
const emit = defineEmits(['analyzed'])
const visible = defineModel({ type: Boolean, default: false })

const loading = ref(false)
const analyzing = ref(false)
const conclusion = ref(null)
const meta = ref(null)
const error = ref('')

watch(visible, (open) => {
  if (open) load()
})

async function load() {
  conclusion.value = null
  meta.value = null
  error.value = ''
  if (!props.reportId) return
  loading.value = true
  try {
    const res = await getRootCause(props.reportId)
    const data = res.data || {}
    if (data.exists && data.result) {
      conclusion.value = data.result
      meta.value = { analyzedAt: data.analyzedAt }
    }
  } catch (e) {
    error.value = '读取根因档案失败'
    console.error('读取根因档案失败', e)
  } finally {
    loading.value = false
  }
}

async function run(overwrite) {
  if (props.readonly || !props.reportId) return
  analyzing.value = true
  error.value = ''
  try {
    const res = await triggerRootCause(props.reportId, overwrite)
    const data = res.data || {}
    // POST 直接返回结论体，读档分支包在 result 里，这里归一化
    conclusion.value = data.result || data
    meta.value = { analyzedAt: data.analyzedAt }
    ElMessage.success(overwrite ? '重新分析完成,档案已更新' : '分析完成,结论已入档')
    emit('analyzed')
  } catch (e) {
    error.value = e.message || '分析失败'
    console.error('根因分析失败', e)
  } finally {
    analyzing.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" title="AI 根因分析" width="680px">
    <div v-loading="loading" class="root-cause-content">
      <div v-if="analyzing" class="loading-tip">AI 正在分析中,请稍候(约 5~30 秒)...</div>

      <el-alert v-else-if="error" :title="error" type="error" :closable="false" />

      <template v-else-if="conclusion">
        <div class="rc-summary">{{ conclusion.summary }}</div>
        <div v-for="(c, i) in conclusion.rootCauses || []" :key="i" class="rc-card">
          <div class="rc-card-title">
            <el-tag size="small" type="danger">{{ c.defectType }}</el-tag>
            <span class="rc-confidence" v-if="c.confidence != null">置信度 {{ c.confidence }}%</span>
          </div>
          <div class="rc-line"><b>可能原因:</b>{{ c.possibleCause }}</div>
          <div class="rc-line" v-if="c.relatedParam && c.relatedParam !== '未知'">
            <b>相关参数:</b>{{ c.relatedParam }}
            <template v-if="c.currentValue && c.currentValue !== '未知'">(当前 {{ c.currentValue }} → 建议 {{ c.suggestedValue }})</template>
          </div>
          <div class="rc-line"><b>建议:</b>{{ c.recommendation }}</div>
        </div>
        <div class="rc-meta" v-if="meta && meta.analyzedAt">分析时间: {{ meta.analyzedAt }}</div>
      </template>

      <el-empty v-else-if="!loading" description="该报告暂无根因结论" :image-size="80" />
    </div>
    <template #footer>
      <el-button @click="visible = false">关闭</el-button>
      <el-tag v-if="readonly" type="info" effect="plain">归档报告 · 只读档案（不触发 AI）</el-tag>
      <template v-else>
        <el-button v-if="!conclusion" type="primary" :loading="analyzing"
                   @click="run(false)">开始分析</el-button>
        <el-button v-else type="warning" :loading="analyzing"
                   @click="run(true)">重新分析</el-button>
      </template>
    </template>
  </el-dialog>
</template>

<style scoped>
.root-cause-content {
  min-height: 200px;
}
.rc-summary {
  background: rgba(255, 255, 255, 0.06);
  border-left: 3px solid #67c23a;
  padding: 10px 12px;
  border-radius: 4px;
  margin-bottom: 12px;
  line-height: 1.6;
}
.rc-card {
  background: rgba(255, 255, 255, 0.04);
  border: 1px solid rgba(255, 255, 255, 0.08);
  border-radius: 6px;
  padding: 10px 12px;
  margin-bottom: 10px;
}
.rc-card-title {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 6px;
}
.rc-confidence { font-size: 12px; color: #909399; }
.rc-line { font-size: 13px; line-height: 1.7; color: #cfd3dc; }
.rc-line b { color: #e0e0e0; margin-right: 4px; }
.rc-meta { font-size: 12px; color: #909399; margin-top: 8px; text-align: right; }
.loading-tip {
  text-align: center;
  padding: 60px 0;
  color: #a0a0a0;
}
</style>