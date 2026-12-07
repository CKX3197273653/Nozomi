<script setup>
import {ref,computed} from 'vue'
import {useRoute,useRouter} from 'vue-router'
import {ElMessage} from 'element-plus'
import {useUserStore} from "@/stores/user.js";
import RainBackground from '@/components/RainBackground.vue'
import ProfileDialog from '@/components/ProfileDialog.vue'

const route = useRoute()
const router = useRouter()
const sidebarOpen = ref(false)
const profileVisible = ref(false)
const userStore = useUserStore()
//从路由配置获取菜单项,普通用户不显示meta.adminOnly页面
const menuItems = computed(() =>
    (route.matched[0]?.children || []).filter(
        item => !item.meta?.adminOnly || userStore.isAdmin
    )
)
// 带 meta.group 的相邻项折成一个二级菜单，其余保持平铺
const menuTree = computed(() => {
  const tree = []
  const groups = new Map()
  for (const item of menuItems.value) {
    const group = item.meta?.group
    if (!group) {
      tree.push({ key: item.path, item })
      continue
    }
    if (!groups.has(group)) {
      const node = { key: 'group:' + group, title: group, icon: item.meta.groupIcon, items: [] }
      groups.set(group, node)
      tree.push(node)
    }
    groups.get(group).items.push(item)
  }
  return tree
})
const displayName = computed(
    ()=> userStore.user?.nickname || userStore.user?.username || '未登录'
)
function handleLogout() {
  userStore.logout()
  ElMessage.success('已退出登录')
  router.push('/login')
}


</script>

<template>
<div class="layout">
  <RainBackground :opacity="0.78" :density="0.9" />
  <!--顶栏-->
  <header class="layout-header">
    <!-- 点标题：开/关侧边栏（与左侧悬停触发条并存，悬停照旧开、离开照旧关） -->
    <button
      type="button"
      class="header-left"
      title="展开 / 收起导航菜单"
      aria-label="展开或收起导航菜单"
      :aria-expanded="sidebarOpen"
      @click="sidebarOpen = !sidebarOpen"
    >
      <span class="header-title">智能质检分析平台</span>
    </button>
    <div class="header-right">
      <!-- 用户信息 + 退出登录 -->
      <div class="user-glass">
        <el-icon class="user-icon"><UserFilled /></el-icon>
        <!-- 点击名字查个人信息：昵称允许重名（同名的"张师傅"可以有两位），
             所以要确认"我是谁、什么权限"只能从这里看 -->
        <span class="user-name" :title="displayName + '（点击查看个人信息）'" @click="profileVisible = true">{{ displayName }}</span>
        <span class="user-sep"></span>
        <button class="logout-btn" type="button" @click="handleLogout">
          <el-icon><SwitchButton /></el-icon>
          <span>退出登录</span>
        </button>
      </div>
    </div>
  </header>
  <!--触发条-->
  <div class="sidebar-trigger" @mouseenter="sidebarOpen = true"></div>

  <!--隐藏式侧边栏-->
  <aside class="layout-sidebar" :class="{open: sidebarOpen}" @mouseleave="sidebarOpen=false" >
    <el-menu :default-active="route.path" :default-openeds="['group:报告管理']" router class="sidebar-menu">
      <template v-for="node in menuTree" :key="node.key">
        <el-sub-menu v-if="node.items" :index="node.key">
          <template #title>
            <el-icon><component :is="node.icon" /></el-icon>
            <span>{{ node.title }}</span>
          </template>
          <el-menu-item v-for="item in node.items" :key="item.path" :index="'/' + item.path">
            <el-icon><component :is="item.meta.icon" /></el-icon>
            <span>{{ item.meta.title }}</span>
          </el-menu-item>
        </el-sub-menu>
        <el-menu-item v-else :index="'/' + node.item.path">
          <el-icon><component :is="node.item.meta.icon" /></el-icon>
          <span>{{ node.item.meta.title }}</span>
        </el-menu-item>
      </template>
    </el-menu>
  </aside>

  <!--主内容区-->
  <main class="layout-main">
    <router-view/>

  </main>

  <!--个人信息弹窗：点顶栏用户名打开-->
  <ProfileDialog v-model="profileVisible" />
</div>
</template>

<style scoped>
.layout {
  position: relative;
  height: 100vh;
  background: #0a0e27;
  color: #e0e0e0;
}
/*  顶栏 */
.layout-header {
  height: 60px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 24px;
  background: rgba(255, 255, 255, 0.03);
  border-bottom: 1px solid rgba(255, 255, 255, 0.08);
}
/* .header-left 原来是 <div>，现在是 <button>：不重置默认样式会出现灰底、边框、
   默认内边距，字体也会被替换成系统 UI 字体 —— 这些全是 <button> 自带的 */
.header-left {
  display: flex;
  align-items: center;
  background: none;
  border: 0;
  padding: 0;
  font: inherit;
  color: inherit;
  cursor: pointer;
}
/* 键盘 Tab 到它时要看得见焦点：button 天生可聚焦，但默认 outline 在深色底上几乎不可见 */
.header-left:focus-visible {
  outline: 2px solid rgba(74, 158, 255, 0.65);
  outline-offset: 4px;
  border-radius: 8px;
}
.header-title {
  font-size: 18px;
  font-weight: 600;
  color: #4a9eff;
}

.header-right {
  display: flex;
  align-items: center;
}

/*  用户信息 + 退出登录（毛玻璃，与 .tech-card 同风格）  */
.user-glass {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 7px 14px;
  border-radius: 12px;
  background: linear-gradient(145deg, rgba(15, 30, 70, 0.55) 0%, rgba(10, 22, 54, 0.68) 100%);
  border: 1px solid rgba(74, 158, 255, 0.22);
  backdrop-filter: blur(8px);
  -webkit-backdrop-filter: blur(8px);
  box-shadow:
      0 0 0 1px rgba(74, 158, 255, 0.06) inset,
      0 4px 18px rgba(0, 0, 0, 0.35);
  transition: all 0.3s ease;
}
.user-glass:hover {
  border-color: rgba(125, 180, 255, 0.45);
  box-shadow:
      0 0 0 1px rgba(125, 180, 255, 0.14) inset,
      0 6px 24px rgba(0, 0, 0, 0.45);
}
.user-icon { color: #4a9eff; font-size: 15px; }
.user-name {
  font-size: 14px;
  color: #cfe0f5;
  max-width: 160px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;     /* 昵称太长就省略号，不撑破顶栏 */
  cursor: pointer;         /* 可点击 → 必须给出手型，否则没人知道能点 */
  transition: color 0.25s ease;
}
.user-name:hover {
  color: #7dd3fc;
}
.user-sep {
  width: 1px;
  height: 16px;
  background: rgba(255, 255, 255, 0.14);
}
.logout-btn {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 2px 4px;
  background: transparent;
  border: none;
  border-radius: 8px;
  color: #a0b6d0;
  font-size: 13px;
  font-family: inherit;
  cursor: pointer;
  transition: all 0.25s ease;
}
.logout-btn:hover {
  color: #ff6b6b;
  background: rgba(255, 107, 107, 0.1);   /* 危险动作 → 悬停变红 */
}
/*  触发条  */
.sidebar-trigger {
  position: fixed;
  left: 0;
  top: 60px;
  width: 8px;
  height: calc(100vh - 60px);
  z-index: 101;
}
/*  侧边栏  */
.layout-sidebar {
  position: fixed;
  left: 0;
  top: 60px;
  width: 200px;
  height: calc(100vh - 60px);
  background: rgba(10, 18, 40, 0.72);
  -webkit-backdrop-filter: blur(10px);
  backdrop-filter: blur(10px);
  border-right: 1px solid rgba(255, 255, 255, 0.08);
  transform: translateX(-100%);
  transition: transform 0.3s ease;
  z-index: 100;
}

.layout-sidebar.open {
  transform: translateX(0);
}
.sidebar-menu {
  background: transparent;
  border-right: none;
}
/* 二级菜单（报告管理 → 报告列表/报告归档）：EP 默认给嵌套 ul 白底，深色栏里会突兀 */
.sidebar-menu :deep(.el-menu) {
  background: transparent;
}
.sidebar-menu :deep(.el-menu-item),
.sidebar-menu :deep(.el-sub-menu__title) {
  background: transparent;
  color: #cfe0f5;
}
.sidebar-menu :deep(.el-menu-item:hover),
.sidebar-menu :deep(.el-sub-menu__title:hover) {
  background: rgba(74, 158, 255, 0.12);
  color: #7dd3fc;
}
.sidebar-menu :deep(.el-menu-item.is-active) {
  background: rgba(74, 158, 255, 0.16);
  color: #4a9eff;
}
.sidebar-menu :deep(.el-menu-item .el-icon),
.sidebar-menu :deep(.el-sub-menu__title .el-icon) {
  color: inherit;
}

/*  主内容区  */
.layout-main {
  position: relative;
  z-index: 1;              /* 内容置于雨滴粒子层之上 */
  padding: 24px;
  height: calc(100vh - 60px);
  overflow-y: auto;
}
</style>