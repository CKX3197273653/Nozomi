<script setup>
import { ref, reactive } from 'vue'
import { useRouter } from 'vue-router'
import { User, Lock, Key } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { login, register } from '@/api/auth'
import { useUserStore } from '@/stores/user.js'
import RainBackground from '@/components/RainBackground.vue'

const userStore = useUserStore()
const router = useRouter()
const activeTab = ref('login')
const loginFormRef = ref(null)
const registerFormRef = ref(null)
const loading = ref(false)

// 登录表单
const loginForm = reactive({
  username: '',
  password: ''
})
const loginRules = {
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }]
}

// 注册表单
const registerForm = reactive({
  username: '',
  password: '',
  confirmPassword: '',
  email: '',
  phone:'',
  nickname: '',
  empNo: ''
})
const registerRules = {
  username: [
    { required: true, message: '请输入用户名', trigger: 'blur' },
    { min: 3, max: 20, message: '用户名长度在 3 到 20 个字符', trigger: 'blur' }
  ],
  password: [
    { required: true, message: '请输入密码', trigger: 'blur' },
    { min: 8, max: 16, message: '密码长度在 8 到 16 个字符', trigger: 'blur' },
    {pattern: /^\S+$/, message: '密码不能包含空格', trigger: 'blur'}
  ],
  confirmPassword: [
    { required: true, message: '请确认密码', trigger: 'blur' },
    { validator: validateConfirmPassword, trigger: 'blur' }
  ],
  email: [
    { required: true, message: '请输入邮箱', trigger: 'blur' },
    { type: 'email', message: '请输入正确的邮箱地址', trigger: 'blur' }
  ],
  nickname: [
    { required: true, message: '请输入昵称', trigger: 'blur' },
    { min: 2, max: 20, message: '昵称长度在 2 到 20 个字符', trigger: 'blur' }
  ],
  phone:[
    { required: true, validator: validatePhone, trigger: 'blur' }
  ],
  empNo: [
    { required: true, message: '请输入员工工号', trigger: 'blur' },
    // 格式按名册实际格式定；种子数据是 E10001~E10010
    { pattern: /^E\d{5}$/, message: '工号格式：E + 5 位数字（如 E10001）', trigger: 'blur' }
  ]
}

// 密码确认验证
function validateConfirmPassword(rule, value, callback) {
  if (value !== registerForm.password) {
    callback(new Error('两次输入密码不一致'))
  } else {
    callback()
  }
}
//手机号验证
function validatePhone(rule, value, callback) {
  if(!value) {
    callback(new Error("请输入手机号"))
  } else if (!/^1[3-9]\d{9}$/.test(value)) {
    callback(new Error('请输入正确的手机号格式'))
  }else {
    callback()
  }
}

// 登录处理
const handleLogin = async () => {
  if (!loginFormRef.value) return
  await loginFormRef.value.validate(async (valid) => {
    if (!valid) return
    loading.value = true
    try {
      const res = await login(loginForm.username, loginForm.password)
      userStore.setToken(res.data.token)
      userStore.setUser(res.data.user)
      
      ElMessage.success('登录成功')
      router.push('/')
    } catch (error) {
      console.log('登录失败', error)
    } finally {
      loading.value = false
    }
  })
}

// 注册处理
const handleRegister = async () => {
  if (!registerFormRef.value) return
  await registerFormRef.value.validate(async (valid) => {
    if (!valid) return
    loading.value = true
    try {
      const res = await register({
        username: registerForm.username,
        password: registerForm.password,
        email: registerForm.email,
        nickname: registerForm.nickname,
        phone:registerForm.phone,
        empNo: registerForm.empNo,
      })
      ElMessage.success('注册成功，请登录')
      // 清空表单
      registerForm.username = ''
      registerForm.password = ''
      registerForm.confirmPassword = ''
      registerForm.email = ''
      registerForm.nickname = ''
      registerForm.phone=''
      registerForm.empNo=''
      // 切换到登录标签
      activeTab.value = 'login'
    } catch (error) {
      console.log('注册失败', error)
    } finally {
      loading.value = false
    }
  })
}
</script>

<template>
  <div class="login-container">
    <!-- 背景 -->
    <RainBackground :opacity="0.95" />
    <div class="login-card">
      <div class="login-header">
        <h2>智能质检</h2>
        <p>Quality Inspection Analytics System</p>
      </div>
      
      <!-- 登录/注册选项卡 -->
      <el-tabs v-model="activeTab" class="login-tabs">
        <!-- 登录选项卡 -->
        <el-tab-pane label="登录" name="login">
          <el-form ref="loginFormRef" :model="loginForm" :rules="loginRules" @keyup.enter="handleLogin">
            <el-form-item prop="username">
              <el-input v-model="loginForm.username" placeholder="请输入用户名或邮箱" :prefix-icon="User" size="large"/>
            </el-form-item>
            <el-form-item prop="password">
              <el-input v-model="loginForm.password" type="password" show-password placeholder="请输入密码" :prefix-icon="Lock" size="large"/>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" class="login-btn" :loading="loading" @click="handleLogin">
                登 录
              </el-button>
            </el-form-item>
          </el-form>
        </el-tab-pane>

        <!-- 注册选项卡 -->
        <el-tab-pane label="注册" name="register">
          <el-form ref="registerFormRef" :model="registerForm" :rules="registerRules">
            <el-form-item prop="username">
              <el-input v-model="registerForm.username" placeholder="请输入用户名" :prefix-icon="User" size="large"/>
            </el-form-item>
            <el-form-item prop="empNo">
              <el-input v-model="registerForm.empNo" placeholder="请输入员工工号" size="large"/>
            </el-form-item>
            <el-form-item prop="password">
              <el-input v-model="registerForm.password" type="password" show-password placeholder="请输入密码" :prefix-icon="Lock" size="large"/>
            </el-form-item>
            <el-form-item prop="confirmPassword">
              <el-input v-model="registerForm.confirmPassword" type="password" show-password placeholder="请确认密码" :prefix-icon="Key" size="large"/>
            </el-form-item>
            <el-form-item prop="email">
              <el-input v-model="registerForm.email" placeholder="请输入邮箱" :prefix-icon="User" size="large"/>
            </el-form-item>
            <el-form-item prop="nickname">
              <el-input v-model="registerForm.nickname" placeholder="请输入昵称" :prefix-icon="User" size="large"/>
            </el-form-item>
            <el-form-item prop="phone">
              <el-input v-model="registerForm.phone" placeholder="请输入手机号" size="large"/>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" class="login-btn" :loading="loading" @click="handleRegister">
                注 册
              </el-button>
            </el-form-item>
          </el-form>
        </el-tab-pane>
      </el-tabs>
    </div>
  </div>
</template>

<style scoped>
.login-container {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 100vh;
  background: linear-gradient(180deg, #030d0c 0%, #061613 100%);
}
.login-card {
  position: relative;
  z-index: 1;
  width: 420px;
  padding: 40px 36px;
  background: linear-gradient(145deg, rgba(8, 28, 24, 0.88) 0%, rgba(3, 16, 14, 0.94) 100%);
  border: 1px solid rgba(0, 200, 155, 0.34);
  border-radius: 16px;
  box-shadow:
      0 0 0 1px rgba(0, 200, 155, 0.12) inset,
      0 10px 40px rgba(0, 0, 0, 0.65),
      0 0 64px rgba(0, 190, 145, 0.30),
      0 0 140px rgba(0, 190, 145, 0.16);
  backdrop-filter: blur(6px);
}
.login-header {
  text-align: center;
  margin-bottom: 32px;
}
.login-header h2 {
  font-size: 24px;
  font-weight: 700;
  background: linear-gradient(90deg, #00c49a 0%, #a8f0c6 100%);
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
  margin: 0 0 8px 0;
}
.login-header p {
  font-size: 13px;
  color: #5c7a72;
  margin: 0;
  letter-spacing: 0.5px;
}
.login-tabs {
  margin-top: 20px;
}
:deep(.el-tabs__nav) {
  width: 100%;
}
:deep(.el-tabs__item) {
  width: 50%;
  text-align: center;
}
.login-btn {
  width: 100%;
  height: 42px;
  font-size: 16px;
  font-weight: 600;
  letter-spacing: 1px;
  border-radius: 12px;
  color: #e9fff8;
  background:
      linear-gradient(180deg, rgba(255, 255, 255, 0.10) 0%, rgba(255, 255, 255, 0.02) 55%, rgba(255, 255, 255, 0) 100%),
      linear-gradient(135deg, rgba(0, 148, 122, 0.26) 0%, rgba(0, 74, 64, 0.14) 100%);
  border: 1px solid rgba(170, 246, 216, 0.30);
  backdrop-filter: blur(12px) saturate(140%);
  -webkit-backdrop-filter: blur(12px) saturate(140%);
  box-shadow:
      inset 0 1px 0 rgba(255, 255, 255, 0.20),
      inset 0 -1px 1px rgba(0, 0, 0, 0.16),
      0 8px 20px rgba(0, 0, 0, 0.26);
  transition:
      transform 0.18s ease,
      background 0.25s ease,
      border-color 0.25s ease,
      box-shadow 0.25s ease;
}
.login-btn:hover {
  transform: translateY(-2px);
  color: #f2fffb;
  background:
      linear-gradient(180deg, rgba(255,255,255,.10) 0%, rgba(255,255,255,.02) 55%, rgba(255,255,255,0) 100%),
      linear-gradient(135deg, rgba(0,148,122,.26) 0%, rgba(0,74,64,.14) 100%);
  border-color: rgba(186, 250, 224, 0.48);
  box-shadow:
      inset 0 1px 0 rgba(255, 255, 255, 0.26),
      inset 0 -1px 1px rgba(0, 0, 0, 0.14),
      0 14px 28px rgba(0, 0, 0, 0.30),
      0 0 22px rgba(0, 190, 145, 0.10);
}
.login-btn:active {
  transform: translateY(0);
  box-shadow:
      inset 0 2px 6px rgba(0, 0, 0, 0.24),
      0 4px 12px rgba(0, 0, 0, 0.22);
}

/* Element Plus 输入框深色适配（绿色系） */
:deep(.el-input__wrapper) {
  background: rgba(8, 28, 24, 0.55) !important;
  box-shadow: 0 0 0 1px rgba(0, 200, 155, 0.30) inset !important;
  border-radius: 10px !important;
}
:deep(.el-input__wrapper.is-focus) {
  box-shadow: 0 0 0 1px rgba(0, 220, 170, 0.95) inset, 0 0 0 3px rgba(0, 200, 155, 0.28) !important;
}
:deep(.el-input__inner) {
  color: #d8fff2 !important;
  height: 42px;
}
:deep(.el-input__inner::placeholder) {
  color: #5c7a72 !important;
}
/* 全局 style.css 对 el-tabs 有 !important 蓝色覆盖；
   此处同优先级但特异性更高（scoped 属性选择器 + !important），仅登录页局部生效 */
:deep(.el-tabs__active-bar) {
  background: linear-gradient(90deg, #00c49a 0%, #a8f0c6 100%) !important;
  box-shadow: 0 0 10px rgba(0, 220, 170, 0.75) !important;
}
:deep(.el-tabs__item.is-active) {
  color: #3be0ae !important;
}
:deep(.el-tabs__item) {
  color: #8aa8a0 !important;
}
:deep(.el-tabs__nav-wrap::after) {
  background: rgba(0, 200, 155, 0.20) !important;
}
</style>