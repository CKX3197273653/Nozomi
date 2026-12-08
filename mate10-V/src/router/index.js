import { createRouter, createWebHistory } from 'vue-router'
import Layout from '@/layout/index.vue'

const routes = [
    {
      path:'/login',
      name:'Login',
      component: ()=> import('@/views/Login.vue'),
      meta:{title:'登录'}
    },
  {
    path: '/',
    component: Layout,
    redirect: '/dashboard',
    children: [
      {
        path: 'dashboard',
        name: 'Dashboard',
        component: () => import('@/views/qc/Dashboard.vue'),
        meta: { title: '质检仪表盘', icon: 'Odometer' }
      },
      {
        path: 'report',
        name: 'Report',
        component: () => import('@/views/qc/Report.vue'),
        meta: { title: '报告列表', icon: 'Document', group: '报告管理', groupIcon: 'Folder' }
      },
      {
        path: 'archive',
        name: 'Archive',
        component: () => import('@/views/qc/Archive.vue'),
        meta: { title: '报告归档', icon: 'Box', group: '报告管理', adminOnly: true }
      },
      {
        path: 'defect',
        name: 'Defect',
        component: () => import('@/views/qc/Defect.vue'),
        meta: { title: '缺陷分析', icon: 'Warning' }
      },
      {
        path: 'trend',
        name: 'Trend',
        component: () => import('@/views/qc/Trend.vue'),
        meta: { title: '趋势分析', icon: 'TrendCharts' }
      },
      {
        path: 'visual3d',
        name: 'Visual3D',
        component: () => import('@/views/qc/Visual3D.vue'),
        meta: { title: '3D可视化', icon: 'View' }
      },
      {
        path: 'qa',
        name: 'QA',
        component: () => import('@/views/qc/QA.vue'),
        meta: { title: '知识问答', icon: 'ChatDotRound' }
      },
      {
        path: 'agent',
        name: 'Agent',
        component: () => import('@/views/qc/Agent.vue'),
        meta: { title: '质检 Agent', icon: 'MagicStick' }
      },
      {
        path: 'monitor',
        name: 'Monitor',
        component: () => import('@/views/admin/Monitor.vue'),
        meta: { title: '系统监控', icon: 'Monitor', adminOnly: true }
      }
    ]
  }
]

const router = createRouter({
  history: createWebHistory(),
  routes
})
router.beforeEach((to) => {
  const token = localStorage.getItem('token')
  // 已登录再访问登录页 -> 首页
  if (to.path === '/login') {
    return token ? '/' : true
  }
  if (!token){
    return '/login'
  }
  if(to.meta?.adminOnly){
    let cached = null
    try{
      cached = JSON.parse(localStorage.getItem('user')||'null')
    }catch{
      cached = null
    }
    if(Number(cached?.userRole)!= 1){
      return '/dashboard'
    }
  }
  return true
})

export default router
