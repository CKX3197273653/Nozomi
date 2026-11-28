<script setup>
import { ref, computed, nextTick } from 'vue'
import { ElMessage } from 'element-plus'
import { agentStream } from '@/api/agent.js'
import MarkdownView from '@/components/MarkdownView.vue'
import {createChat} from "@/api/chat.js";

const question = ref('')
const running = ref(false)
const steps = ref([])
const answer = ref('')
const errorMsg = ref('')
const listRef = ref(null)
const chatId = ref(null)

const currentUserId = () => {
  try {
    return JSON.parse(localStorage.getItem('user') || '{}').id
  } catch {
    return null
  }
}
const ensureChatId = async () => {
  if (chatId.value) return chatId.value
  const res = await createChat(currentUserId(), '质检分析')
  chatId.value = res.data.id
  return chatId.value
}
const handleNewChat = () => {
  chatId.value = null
  reset()
}
const statusText = (s) => ({ running: '调用中…', done: '完成', error: '失败' }[s] || s)
const statusType = (s) => ({ running: 'warning', done: 'success', error: 'danger' }[s] || 'info')

// 从 searchKnowledge 返回的【依据】汇总行里抽文件名与命中段数。
// 为什么解析这一行、而不是数【依据：xxx】出现几次：工具结果后端截断到 800 字符，
// 数出现次数会漏算；而汇总行是 RagService.format() 拼在最前面的，截断也保得住。
const SOURCE_LINE = /【依据】([^\n]+)/
const SOURCE_ITEM = /^(.+)\((\d+)段\)$/
const sources = computed(() => {
  const merged = new Map()
  for (const s of steps.value) {
    const line = SOURCE_LINE.exec(s.result || '')
    if (!line) continue
    for (const part of line[1].split('、')) {
      const item = SOURCE_ITEM.exec(part.trim())
      if (!item) continue
      // 同一文件被多次检索命中时取较大值：它代表"一次检索里最多用到几段"
      merged.set(item[1], Math.max(merged.get(item[1]) || 0, Number(item[2])))
    }
  }
  return [...merged.entries()].map(([source, chunks]) => ({ source, chunks }))
})

function reset() {
  steps.value = []
  answer.value = ''
  errorMsg.value = ''
}

function scrollToBottom() {
  nextTick(() => {
    if (listRef.value) listRef.value.scrollTop = listRef.value.scrollHeight
  })
}

async function send() {
   const q = question.value.trim()
  if (!q) {
    ElMessage.warning('请输入问题')
    return
  }
  if (running.value) return

  reset()
  running.value = true

  try {
    const cid = await ensureChatId()
    await agentStream(q, cid, currentUserId(), {
      onTool(payload) {
        if (payload.status === 'running') {
          steps.value.push({
            id: Date.now() + '-' + Math.random(),
            name: payload.name,
            args: payload.args || '',
            status: 'running',
            result: ''
          })
        } else {
          for (let i = steps.value.length - 1; i >= 0; i--) {
            if (steps.value[i].name === payload.name && steps.value[i].status === 'running') {
              steps.value[i].status = payload.status
              steps.value[i].result = payload.result || ''
              break
            }
          }
        }
        scrollToBottom()
      },

      onMessage(text) {
        answer.value = text
        scrollToBottom()
      },

      onError(msg) {
        errorMsg.value = msg
      }
    })
  } catch (e) {
    errorMsg.value = '请求失败：' + e.message
  } finally {
    running.value = false
    scrollToBottom()
  }
}
</script>

<template>
  <div class="agent-page">
    <!-- 标题 -->
    <div class="page-head">
      <h2>质检分析</h2>
      <p class="sub">
        可以问：某份报告的根因 / 全局合格率 / 产线对比 / 缺陷构成 —— 我会自己查数据库后回答
      </p>
    </div>

    <!-- 输入区 -->
    <div class="input-bar">
      <el-input
        v-model="question"
        :disabled="running"
        @keyup.enter="send" />
      <el-button type="primary" :loading="running" @click="send">
        {{ running ? '分析中' : '开始分析' }}
      </el-button>
      <el-button  type="primary" :disabled="running" @click="handleNewChat">新会话</el-button>
    </div>

    <!-- 轨迹区 -->
    <div ref="listRef" class="trace-area">
      <!-- 工具调用时间线 -->
      <div v-if="steps.length" class="steps">
        <div class="steps-title">
          <el-icon><Tools /></el-icon>
          工具调用轨迹（{{ steps.length }} 次）
        </div>

        <div v-for="(s, i) in steps" :key="s.id" class="step" :class="s.status">
          <div class="step-head">
            <span class="step-index">{{ i + 1 }}</span>
            <span class="step-name">{{ s.name }}</span>
            <el-tag :type="statusType(s.status)" size="small" effect="dark">
              {{ statusText(s.status) }}
            </el-tag>
          </div>
          <div v-if="s.args" class="step-args">参数：{{ s.args }}</div>
          <pre v-if="s.result" class="step-result">{{ s.result }}</pre>
        </div>
      </div>

      <!-- 最终答案 -->
      <div v-if="answer" class="answer">
        <div class="answer-title">
          <el-icon><Document /></el-icon>
          分析结论
        </div>
        <div class="answer-body">
          <MarkdownView :text="answer" :throttle="0" />
        </div>
        <!-- 依据：来自本轮所有 searchKnowledge 的检索汇总,后端已按文件聚合 -->
        <div v-if="sources.length" class="answer-sources">
          <span class="sources-label">依据</span>
          <span v-for="s in sources" :key="s.source" class="source-tag">
            {{ s.source }}<em class="source-chunks">命中 {{ s.chunks }} 段</em>
          </span>
        </div>
      </div>

      <!-- 错误 -->
      <el-alert v-if="errorMsg" :title="errorMsg" type="error" :closable="false" show-icon />

      <!-- 等待提示 -->
      <div v-if="running && !steps.length" class="hint">
        <el-icon class="is-loading"><Loading /></el-icon>
        模型正在思考…
      </div>
    </div>
  </div>
</template>

<style scoped>
.agent-page {
  max-width: 960px;
  margin: 0 auto;
}

.page-head {
  margin-bottom: 16px;
}
.page-head h2 {
  margin: 0 0 6px;
  font-size: 20px;
  color: #4a9eff;
}
.sub {
  margin: 0;
  font-size: 13px;
  color: #7a7f9a;
}

.input-bar {
  display: flex;
  gap: 12px;
  margin-bottom: 20px;
}

.trace-area {
  max-height: calc(100vh - 260px);
  overflow-y: auto;
  padding-right: 6px;
}

.steps-title {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  color: #7a7f9a;
  margin-bottom: 10px;
}

/* 工具卡片 */
.step {
  border: 1px solid rgba(255, 255, 255, 0.08);
  border-left: 3px solid #4a9eff;
  border-radius: 6px;
  padding: 10px 14px;
  margin-bottom: 10px;
  background: rgba(255, 255, 255, 0.03);
}
.step.running {
  border-left-color: #e6a23c;
}
.step.done {
  border-left-color: #67c23a;
}
.step.error {
  border-left-color: #f56c6c;
}

.step-head {
  display: flex;
  align-items: center;
  gap: 10px;
}
.step-index {
  width: 20px;
  height: 20px;
  line-height: 20px;
  text-align: center;
  border-radius: 50%;
  background: rgba(74, 158, 255, 0.18);
  color: #4a9eff;
  font-size: 12px;
}
.step-name {
  font-family: Consolas, Monaco, monospace;
  font-size: 14px;
  color: #e0e0e0;
  flex: 1;
}

.step-args {
  margin-top: 6px;
  font-size: 12px;
  color: #7a7f9a;
  font-family: Consolas, Monaco, monospace;
}

.step-result {
  margin: 8px 0 0;
  padding: 8px 10px;
  max-height: 220px;
  overflow-y: auto;
  background: rgba(0, 0, 0, 0.25);
  border-radius: 4px;
  font-size: 12px;
  line-height: 1.6;
  color: #a8b0c8;
  white-space: pre-wrap;
  word-break: break-word;
}

.answer {
  margin-top: 18px;
  border: 1px solid rgba(74, 158, 255, 0.3);
  border-radius: 6px;
  background: rgba(74, 158, 255, 0.05);
  overflow: hidden;
}
.answer-title {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 10px 14px;
  font-size: 14px;
  color: #4a9eff;
  border-bottom: 1px solid rgba(74, 158, 255, 0.2);
}
.answer-body {
  padding: 14px;
  /*
   * 这里【不能】再写 white-space: pre-wrap:
   * markdown-it 输出的 HTML 里, 块元素之间是有换行符的("</h2>\n<p>"),
   * pre-wrap 会把这些换行【当作文本换行渲染】→ 每个标题/段落之间多出一整行空白。
   * 纯文本时代靠它保留换行, 现在是 HTML 结构自己负责排版, 必须去掉。
   */
}

.hint {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 20px 0;
  font-size: 14px;
  color: #7a7f9a;
}

/* 依据标签 */
.answer-sources {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  padding: 0 14px 14px;
}
.sources-label {
  font-size: 11px;
  color: #7a7f9a;
  letter-spacing: 1px;
}
.source-tag {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 2px 8px;
  border-radius: 10px;
  border: 1px solid rgba(74, 158, 255, 0.28);
  background: rgba(74, 158, 255, 0.08);
  font-size: 11px;
  color: #9dc4f5;
  font-family: Consolas, Monaco, monospace;
}
.source-chunks {
  font-style: normal;
  color: #6f86a8;
}
</style>
