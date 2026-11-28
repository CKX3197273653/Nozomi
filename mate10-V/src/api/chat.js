import request from '@/utils/request'

export function createChat(userId, title) {
    return request.post('/ai/chat', { userId, title })
}

export function chatRecord(data) {
    return request.post('/ai/chatRecord', data)
}

export async function chatStream(data, onChunk, onSources) {
    const token = localStorage.getItem('token')

    const resp = await fetch('/ai/chat/stream', {
        method: 'POST',
        headers: {
            'Content-Type': 'application/json; charset=utf-8',
            'Authorization': 'Bearer ' + token
        },
        body: JSON.stringify(data)
    })

    if (!resp.ok) {
        throw new Error('HTTP ' + resp.status)
    }

    const reader = resp.body.getReader()
    const decoder = new TextDecoder('utf-8')
    let buffer = ''

    while (true) {
        const { done, value } = await reader.read()
        if (done) break

        buffer += decoder.decode(value, { stream: true })

        // 按 \n\n 切分出完整消息
        let idx
        while ((idx = buffer.indexOf('\n\n')) !== -1) {
            const raw = buffer.slice(0, idx)
            buffer = buffer.slice(idx + 2)

            let eventName = 'message'
            const dataLines = []

           for (const line of raw.split('\n')) {
               if (line.startsWith('event:')) {
                   eventName = line.slice(6).trim()
               }else if(line.startsWith('data:')){
                   //SSE规范,含换行的data会被拆成多个`data行`,先收集最后用\n拼,直接+=会丢掉所有换行,单行时去掉冒号后可选的一个空格,和api/agent.js保持一致
                   dataLines.push(line.slice(5).replace(/^ /, ''))
               }
           }
           const data = dataLines.join('\n')

            if (eventName === 'done'){
                reader.cancel()
                return
            }
            // 依据事件：后端在开始吐字前推一次 [{source, chunks}]
            // 它和真正注入给模型的资料是同一批（不是前端另查一遍），所以标签不会说谎
            if (eventName === 'sources') {
                try {
                    if (onSources) onSources(JSON.parse(data))
                } catch (e) {
                    console.warn('[chat] sources 解析失败：', data)
                }
                continue
            }
            if (data) onChunk(data)
        }
    }
}