import axios from 'axios'
import { ElMessage } from 'element-plus'
import router from "@/router/index.js";

const service = axios.create({
  baseURL: '',
  timeout: 30000
})

// 请求拦截器
service.interceptors.request.use(
  config => {
    const token = localStorage.getItem('token')
      if (token){
          config.headers['Authorization'] = 'Bearer ' + token
      } return config
  },
    error => {
      return Promise.reject(error)
    }
)

// 响应拦截器
service.interceptors.response.use(
    response => {
        const res = response.data
        if (res.code !== 200) {
            ElMessage.error(res.msg || '请求失败')
            return Promise.reject(new Error(res.msg || '请求失败'))
        }
        return res
    },
    error => {
        const status = error.response && error.response.status
        // 后端错误响应体统一是 {code,msg,data}。非 2xx 时 axios 只会给
        // error.message（"Request failed with status code 400"），必须自己把 msg 取出来，
        // 否则全站错误提示会变成英文技术文案。
        const body = error.response && error.response.data
        const msg = (body && body.msg) ? body.msg : (error.message || '网络错误')

        // 401 = Token 过期或未授权
        if (status === 401) {
            if (router.currentRoute.value.path === '/login') {
                // 登录页上的 401 是"账号密码错"，不是"会话过期"：
                // 这里再跳一次 /login 只会触发重复导航告警，凭证也不用清（本来就没有）
                ElMessage.error(msg)
            } else {
                ElMessage.warning(msg || '登录已过期，请重新登录')
                localStorage.removeItem('token')
                localStorage.removeItem('user')
                router.push('/login')
            }
        } else {
            ElMessage.error(msg)
        }
        return Promise.reject(error)
    }
)
//重试机制
service.interceptors.response.use(
    response => response,
    async error => {
        if (error.response?.status === 429){
            await new Promise(resolve => setTimeout(resolve, 1000))
            return service(error.config)
        }
        return Promise.reject(error)
    }
)

export default service
