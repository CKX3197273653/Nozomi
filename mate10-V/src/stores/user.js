import { defineStore } from 'pinia'
import { ref, computed } from 'vue'

export const useUserStore = defineStore('user',()=>{
    //刷新页面后, store会重置,初始化时从localStorage回填.保证顶栏能显示用户名
    function readCachedUser() {
        try{
            return JSON.parse(localStorage.getItem('user')||'null')
        }catch {
            return null
        }
    }
    const user = ref(readCachedUser())
    const token = ref(localStorage.getItem('token') || null)

    function setUser(userData){
        user.value = userData
        try{
            //同时落盘:不写的话刷新就丢,顶栏用户名变空
            localStorage.setItem('user',JSON.stringify(userData))
        }catch {
            //忽略是序列化失败
        }
    }

    function setToken(newToken) {
        token.value = newToken
        localStorage.setItem('token', newToken)
    }

    function logout() {
        //先通知服务端把当前 token 的 jti 拉黑（fire-and-forget），再清本地。
        //必须放在清 token 之前 —— 请求头要从 localStorage 取 token。
        //用原生 fetch 而不是 axios：登出不该弹任何错误提示，也不该触发拦截器的 401 跳转。
        const t = localStorage.getItem('token')
        if (t) {
            fetch('/blocker/user/logout', {
                method: 'POST',
                headers: { Authorization: 'Bearer ' + t }
            }).catch(() => {})
        }
        user.value = null
        token.value = null
        localStorage.removeItem('token')
        localStorage.removeItem('user')
    }
    const isAdmin = computed(() => Number(user.value?.userRole) === 1)
    return { user, token, isAdmin, setUser, setToken, logout }
    }
)