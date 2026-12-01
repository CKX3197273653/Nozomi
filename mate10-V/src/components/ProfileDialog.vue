<script setup>
import { ref, computed, watch } from 'vue'
import { getMyProfile } from '@/api/auth.js'
import { roleText } from '@/constants/role.js'

const props = defineProps({ modelValue: { type: Boolean, default: false } })
const emit = defineEmits(['update:modelValue'])

const visible = computed({
  get: () => props.modelValue,
  set: (v) => emit('update:modelValue', v)
})

const loading = ref(false)
const profile = ref({})

// 每次打开都重新拉一次：管理员可能刚改过邮箱/手机号，
// 而顶栏 displayName 来自 localStorage 里的登录快照，那是登录那一刻的旧值
async function load() {
  loading.value = true
  try {
    const res = await getMyProfile()
    profile.value = res?.data || {}
  } catch (e) {
    // 错误提示已由 request.js 拦截器统一弹出，这里只留痕，不重复弹
    console.warn('[Profile] 加载个人信息失败', e)
  } finally {
    loading.value = false
  }
}

watch(visible, (v) => {
  if (v) load()
})

const rows = computed(() => [
  { label: '用户名', value: profile.value.username },
  { label: '昵称', value: profile.value.nickname },
  { label: '员工工号', value: profile.value.empNo },
  { label: '邮箱', value: profile.value.email },
  { label: '手机号', value: profile.value.phone },
  { label: '角色', value: roleText(profile.value.userRole) }
])
</script>

<template>
  <el-dialog
      v-model="visible"
      title="个人信息"
      width="440px"
      append-to-body
      class="profile-dialog"
  >
    <div v-loading="loading" class="profile-body">
      <div v-for="row in rows" :key="row.label" class="profile-row">
        <span class="profile-label">{{ row.label }}</span>
        <!-- 空值显示「—」而不是留白：留白分不清"没有数据"和"没加载出来" -->
        <span class="profile-value">{{ row.value || '—' }}</span>
      </div>
      <p class="profile-tip">
        邮箱与手机号全系统唯一，如需修改请联系管理员。
      </p>
    </div>
  </el-dialog>
</template>

<!-- 非 scoped：el-dialog 会 teleport 到 body，scoped 的 :deep 选择器够不到；
     用唯一类名 .profile-dialog 收敛作用域，不会外泄 -->
<style>
.profile-dialog.el-dialog {
  background: linear-gradient(145deg, rgba(15, 30, 70, 0.96) 0%, rgba(10, 22, 54, 0.98) 100%);
  border: 1px solid rgba(74, 158, 255, 0.28);
  border-radius: 14px;
  box-shadow: 0 12px 40px rgba(0, 0, 0, 0.6);
}
.profile-dialog .el-dialog__title {
  color: #cfe0f5;
  font-size: 16px;
  font-weight: 600;
}
.profile-dialog .el-dialog__header {
  border-bottom: 1px solid rgba(255, 255, 255, 0.08);
  padding-bottom: 12px;
}
.profile-dialog .el-dialog__body {
  padding: 16px 20px 20px;
}
.profile-dialog .profile-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 10px 0;
  border-bottom: 1px dashed rgba(255, 255, 255, 0.06);
}
.profile-dialog .profile-row:last-of-type {
  border-bottom: none;
}
.profile-dialog .profile-label {
  color: #8ba6c9;
  font-size: 13px;
  flex: 0 0 84px;
}
.profile-dialog .profile-value {
  color: #e6f0ff;
  font-size: 14px;
  text-align: right;
  word-break: break-all;
}
.profile-dialog .profile-tip {
  margin: 14px 0 0;
  padding-top: 12px;
  border-top: 1px solid rgba(255, 255, 255, 0.06);
  color: #6f86a6;
  font-size: 12px;
  line-height: 1.6;
}
</style>