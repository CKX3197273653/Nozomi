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
        user.value = null
        token.value = null
        localStorage.removeItem('token')
        localStorage.removeItem('user')
    }
    const isAdmin = computed(() => Number(user.value?.userRole) === 1)
    return { user, token, isAdmin, setUser, setToken, logout }
    }
)