<script setup>
import { ref, reactive, nextTick, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  initQcKnowledge,
  clearKnowledge
} from '@/api/rag'
import {createChat,chatStream } from "@/api/chat.js";
import MarkdownView from '@/components/MarkdownView.vue'
import { useUserStore } from '@/stores/user.js'

const userStore = useUserStore()

// 对话消息列表
const messageList = ref([
  {
    role: 'assistant',
    content: '你好!我是质检知识问答助手。你可以问我关于质检、缺陷、报告等相关问题。\n\n 提示:使用"质检问答"模式前,请先点击左侧"重新装载内置知识"。'
  }
])
const chatId = ref(null)
const currentUserId = () => {
  try {
    return JSON.parse(localStorage.getItem('user') || '{}').id
  }catch {
    return null
  }
}
// 首次发送时创建会话
const ensureChatId = async () => {
  if (chatId.value) return chatId.value
  const res = await createChat(currentUserId(), '新对话')
  chatId.value = res.data.id
  return chatId.value
}
// 新建会话
const handleNewChat = () => {
  chatId.value = null
  messageList.value = [{ role: 'assistant', content: '你好！我是质检知识问答助手。' }]
}
//输入框
const inputMessage = ref('')
const sending = ref(false)
//问答模式
const mode = ref('qc')  // 'qc' = 质检问答, 'general' = 通用问答
//知识库操作状态
const initLoading = ref(false)
const clearLoading = ref(false)
// 自动滚动
const chatBodyRef = ref(null)
//滚动到底部
const scrollToBottom = async () => {
  await nextTick()
  if (chatBodyRef.value) {
    chatBodyRef.value.scrollTop = chatBodyRef.value.scrollHeight
  }
}
//发送消息
const handleSend = async () => {
  const question = inputMessage.value.trim()
  if (!question) {
    ElMessage.warning('请输入问题')
    return
  }
  if (sending.value) {
    ElMessage.warning('AI 正在思考中,请稍候')
    return
  }
  //添加用户消息
  messageList.value.push({
    role: 'user',
    content: question
  })
  inputMessage.value = ''
  await scrollToBottom()

  //AI占位消息
  const aiMessageIndex = messageList.value.length
  messageList.value.push({
    role: 'assistant',
    content: '',
    loading: true,
    sources: []
  })
  await scrollToBottom()
  // 调用接口
  sending.value = true
  try {
    // 根据模式选择接口
    const cid = await ensureChatId()
    await chatStream({
      userId:currentUserId(),
      chatId:cid,
      message:question,
      mode:mode.value === 'qc'?'qc' : 'general'
    },
        (chunk) => {
      //每收到一段就追加到消息里
          messageList.value[aiMessageIndex].content += chunk
          scrollToBottom()
        },
        (sources) => {
          //后端推来的依据与该次注入模型的资料是同一批,直接展示,不在前端二次检索
          messageList.value[aiMessageIndex].sources = Array.isArray(sources) ? sources : []
        }
    )

    // 更新 AI 消息内容
    messageList.value[aiMessageIndex].loading = false
  } catch (error) {
    messageList.value[aiMessageIndex].content = '抱歉,回答失败,请稍后重试'
    messageList.value[aiMessageIndex].loading = false
    console.error('问答失败:', error)
  } finally {
    sending.value = false
    await scrollToBottom()
  }
}
const handleKeydown = (e) => {
  if (e.key === 'Enter' && !e.shiftKey) {
    e.preventDefault()
    handleSend()
  }
}
// 重新装载内置知识（只替换内置文档，上传的保留）
const handleInitKnowledge = async () => {
  initLoading.value = true
  try {
    const res = await initQcKnowledge()
    const n = res && res.data != null ? res.data : 0
    ElMessage.success(`已装载 ${n} 篇内置文档，你上传的文档未受影响`)
  } catch (error) {
    console.error('装载内置知识失败:', error)
  } finally {
    initLoading.value = false
  }
}
//清空全部知识（内置 + 上传，不可恢复）
const handleClearKnowledge = () => {
  ElMessageBox.confirm(
      '确定要清空全部知识吗？内置文档和你上传的文件都会被删除，且不可恢复。',
      '清空全部确认',
      {
        confirmButtonText: '确定全部清空',
        cancelButtonText: '取消',
        type: 'warning'
      }
  ).then(async () => {
    clearLoading.value = true
    try {
      await clearKnowledge()
      ElMessage.success('已清空全部知识库')
    } catch (error) {
      console.error('清空知识库失败:', error)
    } finally {
      clearLoading.value = false
    }
  }).catch(() => {})
}
//切换模式
const handleModeChange = (value) => {
  const tip = value === 'qc'
      ? '已切换到「质检问答」模式:基于知识库查标准;数据统计类问题请用「质检 Agent」'
      : '已切换到「通用问答」模式,将使用通用 AI 回答'
  ElMessage.info(tip)
}
//清空对话
const handleClearChat = () => {
  ElMessageBox.confirm('确定要清空当前对话记录吗?', '提示', {
    confirmButtonText: '确定',
    cancelButtonText: '取消',
    type: 'info'
  }).then(() => {
    messageList.value = [
      {
        role: 'assistant',
        content: '对话已清空,有什么可以帮你的吗?'
      }
    ]
  }).catch(() => {})
}
//初始化
onMounted(() => {
  scrollToBottom()
})
</script>

<template>
  <div class="qa-page">
    <!-- 页面标题 -->
    <div class="page-header">
      <h2>知识问答</h2>
      <p class="page-desc">基于 RAG 的智能问答,支持质检知识库与通用问答</p>
    </div>

    <!--左侧知识库管理 + 右侧对话区 -->
    <div class="qa-container">
      <!--知识库管理 -->
      <aside class="qa-sidebar">
        <div class="sidebar-title">知识库管理</div>

        <!-- 操作按钮 -->
        <div class="kb-actions" v-if="userStore.isAdmin">

          <el-button
              type="primary"
              :loading="initLoading"
              @click="handleInitKnowledge"
              style="width: 100%"
          >
            <el-icon><MagicStick /></el-icon>
            重新装载内置知识
          </el-button>

          <el-button
              type="danger"
              :loading="clearLoading"
              @click="handleClearKnowledge"
              style="width: 100%"
          >
            <el-icon><Delete /></el-icon>
            清空全部知识
          </el-button>
          <div class="kb-hint">
            「装载」只替换内置文档，上传的会保留；「清空」两者都删，不可恢复。
          </div>
        </div>

        <!-- 模式切换 -->
        <div class="mode-section">
          <div class="mode-title">问答模式</div>
          <el-radio-group v-model="mode" @change="handleModeChange" class="mode-group">
            <el-radio value="qc">质检问答</el-radio>
            <el-radio value="general">通用问答</el-radio>
          </el-radio-group>
          <div class="mode-tip">
            <span v-if="mode === 'qc'">
              💡 检索的是你上传的<b>质量标准、判定规范</b>（点上方「重新装载内置知识」后可查内置文档）
            </span>
            <span v-else>
              💡 使用通用 AI,知识库不参与回答
            </span>
            <!-- 定位引导: 本页没有数据库工具, 用户在这里问合格率一定会得到"我没有数据" -->
            <div v-if="mode === 'qc'" class="tip-sub">
              查合格率、趋势、产线对比这类<b>数据问题</b>,请用左侧「质检 Agent」—— 它有数据库查询工具
            </div>
          </div>
        </div>

        <!-- 使用说明 -->
        <div class="usage-tip">
          <div class="tip-title">使用说明</div>
          <ul class="tip-list">
            <li>质检问答:查标准与规范(先「重新装载内置知识」)</li>
            <li>数据类问题:合格率 / 趋势 / 产线对比 → 用「质检 Agent」</li>
            <li>通用问答:可直接提问</li>
            <li>Enter 发送,Shift+Enter 换行</li>
          </ul>
        </div>
      </aside>

      <!-- 对话区 -->
      <section class="qa-chat">
        <!-- 对话头部 -->
        <div class="chat-header">
          <span class="chat-title">
            {{ mode === 'qc' ? '质检问答助手' : '通用问答助手' }}
          </span>
          <el-button text size="small" @click="handleClearChat">
            <el-icon><Delete /></el-icon>
            清空对话
          </el-button>
        </div>

        <!-- 消息列表 -->
        <div ref="chatBodyRef" class="chat-body">
          <div
              v-for="(msg, index) in messageList"
              :key="index"
              class="message-item"
              :class="msg.role === 'user' ? 'message-user' : 'message-ai'"
          >
            <!-- 头像 -->
            <div class="message-avatar">
              <el-icon v-if="msg.role === 'user'"><User /></el-icon>
              <el-icon v-else><ChatDotRound /></el-icon>
            </div>
            <!-- 消息内容 -->
            <div class="message-content">
              <div class="message-role">
                {{ msg.role === 'user' ? '我' : 'AI 助手' }}
              </div>
              <div class="message-text">
                <!-- 只有 AI 回答走 Markdown; 用户自己的话原样显示, 不解析 -->
                <MarkdownView v-if="msg.role === 'assistant' && msg.content" :text="msg.content" :live="msg.loading" />
                <pre v-else-if="msg.content">{{ msg.content }}</pre>
                <div v-if="msg.loading && !msg.content" class="loading-dots">
                  <span></span><span></span><span></span>AI 正在思考...</div>
              </div>
              <!-- 依据:本次回答实际检索到的文件,和注入给模型的是同一批 -->
              <div v-if="msg.role === 'assistant' && msg.sources && msg.sources.length" class="message-sources">
                <span class="sources-label">依据</span>
                <span v-for="s in msg.sources" :key="s.source" class="source-tag">
                  {{ s.source }}<em class="source-chunks">命中 {{ s.chunks }} 段</em>
                </span>
              </div>
            </div>
          </div>
        </div>

        <!-- 输入区 -->
        <div class="chat-input">
          <el-input
              v-model="inputMessage"
              type="textarea"
              :rows="2"
              placeholder="输入你的问题... (Enter 发送, Shift+Enter 换行)"
              resize="none"
              :disabled="sending"
              @keydown="handleKeydown"
          />
          <el-button
              type="primary"
              :loading="sending"
              :disabled="!inputMessage.trim()"
              @click="handleSend"
              class="send-btn"
          >
            <el-icon><Promotion /></el-icon>
            发送
          </el-button>
        </div>
      </section>
    </div>

  </div>
</template>

<style scoped>
.qa-page {
  color: #e0e0e0;
  height: calc(100vh - 108px);
}

/* 页面标题 */
.page-header {
  margin-bottom: 20px;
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

/* 主体容器 */
.qa-container {
  display: grid;
  grid-template-columns: 280px 1fr;
  gap: 16px;
  height: calc(100% - 60px);
}

/* 左侧侧边栏 */
.qa-sidebar {
  background: rgba(255, 255, 255, 0.03);
  border: 1px solid rgba(255, 255, 255, 0.08);
  border-radius: 12px;
  padding: 20px;
  overflow-y: auto;
}
.sidebar-title {
  font-size: 16px;
  font-weight: 600;
  color: #4a9eff;
  margin-bottom: 20px;
}

/* 知识库操作按钮 */
.kb-actions {
  display: flex;
  flex-direction: column;
  gap: 12px;
  margin-bottom: 24px;
}

/* 两个按钮语义差别很大，必须写在按钮旁边，而不是藏进确认框 */
.kb-hint {
  font-size: 11px;
  line-height: 1.6;
  color: #6f7590;
}

/* 模式切换 */
.mode-section {
  padding: 16px;
  background: rgba(255, 255, 255, 0.02);
  border-radius: 8px;
  margin-bottom: 20px;
}
.mode-title {
  font-size: 14px;
  font-weight: 600;
  color: #e0e0e0;
  margin-bottom: 12px;
}
.mode-group {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.mode-tip {
  margin-top: 10px;
  font-size: 12px;
  color: #a0a0a0;
}
.mode-tip b {
  color: #cfe0ff;
  font-weight: 600;
}
.tip-sub {
  margin-top: 8px;
  padding: 7px 9px;
  border-left: 2px solid rgba(74, 158, 255, 0.5);
  background: rgba(74, 158, 255, 0.08);
  border-radius: 0 4px 4px 0;
  font-size: 12px;
  line-height: 1.65;
  color: #9fb4d4;
}
.tip-sub b {
  color: #cfe0ff;
  font-weight: 600;
}

/* 使用说明 */
.usage-tip {
  padding: 16px;
  background: rgba(74, 158, 255, 0.05);
  border: 1px solid rgba(74, 158, 255, 0.15);
  border-radius: 8px;
}
.tip-title {
  font-size: 13px;
  font-weight: 600;
  color: #4a9eff;
  margin-bottom: 8px;
}
.tip-list {
  list-style: none;
  padding: 0;
  margin: 0;
}
.tip-list li {
  font-size: 12px;
  color: #a0a0a0;
  padding: 4px 0;
  padding-left: 12px;
  position: relative;
}
.tip-list li::before {
  content: '•';
  position: absolute;
  left: 0;
  color: #4a9eff;
}

/* 右侧对话区 */
.qa-chat {
  background: rgba(255, 255, 255, 0.03);
  border: 1px solid rgba(255, 255, 255, 0.08);
  border-radius: 12px;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

/* 对话头部 */
.chat-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 16px 20px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.08);
}
.chat-title {
  font-size: 16px;
  font-weight: 600;
  color: #4a9eff;
}

/* 消息列表 */
.chat-body {
  flex: 1;
  overflow-y: auto;
  padding: 20px;
}

/* 单条消息 */
.message-item {
  display: flex;
  gap: 12px;
  margin-bottom: 24px;
}
.message-user {
  flex-direction: row-reverse;
}
.message-avatar {
  width: 36px;
  height: 36px;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 18px;
  flex-shrink: 0;
}
.message-ai .message-avatar {
  background: rgba(74, 158, 255, 0.15);
  color: #4a9eff;
}
.message-user .message-avatar {
  background: rgba(103, 194, 58, 0.15);
  color: #67c23a;
}

/* 消息内容 */
.message-content {
  max-width: 70%;
}
.message-user .message-content {
  text-align: right;
}
.message-role {
  font-size: 12px;
  color: #a0a0a0;
  margin-bottom: 4px;
}
.message-text {
  display: inline-block;
  padding: 12px 16px;
  border-radius: 12px;
  font-size: 14px;
  line-height: 1.6;
  text-align: left;
}
.message-ai .message-text {
  background: rgba(255, 255, 255, 0.05);
  color: #e0e0e0;
}
.message-user .message-text {
  background: rgba(74, 158, 255, 0.15);
  color: #e0e0e0;
}

/* 消息文本 pre 样式 */
.message-text pre {
  white-space: pre-wrap;
  word-wrap: break-word;
  margin: 0;
  font-family: inherit;
}

/*
 * 含图表或表格的回答需要横向空间:
 * 气泡是 inline-block(靠内容撑宽), 宽内容会被压到 min-width, 图表看着很局促。
 * 只对包含 chart/table 的气泡放开到消息区宽度, 普通短回答仍然是紧凑气泡。
 */
.message-ai .message-text:has(.md-chart),
.message-ai .message-text:has(table) {
  width: 100%;
}

/* 依据标签：仅在 AI 气泡下、且确实检索到文件时出现（general 模式为空，不留空壳） */
.message-sources {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin-top: 6px;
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

/* 加载动画 */
.loading-dots {
  display: flex;
  align-items: center;
  gap: 4px;
  color: #a0a0a0;
}
.loading-dots span {
  width: 6px;
  height: 6px;
  background: #4a9eff;
  border-radius: 50%;
  animation: dot-bounce 1.4s infinite;
}
.loading-dots span:nth-child(2) { animation-delay: 0.2s; }
.loading-dots span:nth-child(3) { animation-delay: 0.4s; }
@keyframes dot-bounce {
  0%, 80%, 100% { transform: scale(0); opacity: 0.5; }
  40% { transform: scale(1); opacity: 1; }
}

/* 输入区 */
.chat-input {
  display: flex;
  gap: 12px;
  padding: 16px 20px;
  border-top: 1px solid rgba(255, 255, 255, 0.08);
  align-items: flex-end;
}
.send-btn {
  height: 60px;
}

/* 响应式:小屏幕 */
@media (max-width: 900px) {
  .qa-container {
    grid-template-columns: 1fr;
  }
  .qa-sidebar {
    display: none;
  }
}
</style>