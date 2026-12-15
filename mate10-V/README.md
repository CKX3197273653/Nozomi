# mate10-V · 前端

> 基于 **Vue 3 + Vite** 的单页应用，配套后端 `mate10`（Spring Boot，`:8080`）。
> 以深色科技风的管理界面承载质检业务：报告管理、缺陷分析、趋势统计、3D 可视化、知识问答与质检 Agent。

---

## 一、页面与路由

| 路由 | 页面 | 说明 |
|---|---|---|
| `/login` | 登录 | 用户名密码登录；注册以标签页形式内置在同一页（无独立注册路由） |
| `/dashboard` | 质检仪表盘 | 报告数、缺陷构成、产线分布等概览 |
| `/report` | 报告管理 | 上传报告、状态流转、查看 AI 识别的缺陷、触发根因分析 |
| `/archive` | 报告归档 | 已归档报告列表，按归档时间倒序，可查看 / 取消归档（ADMIN） |
| `/defect` | 缺陷分析 | 缺陷列表、类型 / 严重程度统计、人工确认 |
| `/trend` | 趋势分析 | 按天、生产线、批次的缺陷趋势图表 |
| `/visual3d` | 3D 可视化 | Three.js 加载工件模型并渲染缺陷点 |
| `/qa` | 知识问答 | RAG 对话、初始化知识库、上传知识文档 |
| `/agent` | 质检 Agent | 模型自主调用工具分析，实时展示工具调用轨迹 |

根路径 `/` 重定向到 `/dashboard`；除 `/login` 外的所有路由受登录守卫保护（无 token 跳登录页）。

---

## 二、技术栈

| 用途 | 选型 |
|---|---|
| 框架 | Vue 3（`<script setup>` 单文件组件） |
| 构建 | Vite |
| 路由 / 状态 | Vue Router（历史模式）· Pinia |
| UI | Element Plus + 图标库 |
| 图表 | ECharts |
| 3D | Three.js |
| 请求 | Axios（统一封装 + 拦截器注入 token） |
| 流式 | 原生 `fetch` + `ReadableStream`（见第四节） |

---

## 三、目录结构

```
src/
├── api/          接口封装：auth.js / chat.js / agent.js / qc.js / rag.js
├── views/
│   ├── Login.vue
│   └── qc/       Dashboard / Report / Defect / Trend / Visual3D / QA / Agent
├── components/3d/  ModelViewer.vue + GLB 模型
├── layout/       主布局（侧边菜单 + 顶栏）
├── router/       路由表与登录守卫
└── stores/       Pinia 用户状态（user.js）
```

---

## 四、两个关键技术点

### 1. 流式接口必须用 `fetch`，不能用 `EventSource`

`EventSource` 无法携带 `Authorization` 头，因此 `api/chat.js` 与 `api/agent.js` 使用原生 `fetch` 读取 `ReadableStream`，手动解析 SSE。

解析有两条硬性要求：

- **按 `\n\n` 切分并维护缓冲区**：网络 chunk 是任意切分的，会出现「半截事件」；
- **多行 `data:` 必须用 `\n` 拼回**：后端 `message` 事件是含换行的 Markdown，SSE 规范会把它拆成多个 `data:` 行，直接拼接会丢掉换行，结论显示成一整行。

同时 **不能依赖「连接关闭」判断流结束** —— 经 Vite / Nginx 代理时关闭信号可能丢失，界面会永久卡在「思考中」。必须识别显式的 `event:done`。

### 2. 3D 可视化需要构建配置支持

`components/3d/ModelViewer.vue` 通过 Three.js 加载 `.glb` 模型，因此 `vite.config.js` 中必须保留：

```js
assetsInclude: ['**/*.glb']
```

---

## 五、启动与构建

```bash
npm install
npm run dev        # 开发服务器 http://localhost:5173
npm run build      # 生产构建 → dist/
npm run preview    # 预览构建产物
```

环境要求：Node.js **20.19+ 或 22.12+**（Vite 版本要求）；后端需已启动在 `http://localhost:8080`。

### 开发代理

`vite.config.js` 已配置代理，开发环境无需处理跨域：

| 前缀 | 目标 | 用途 |
|---|---|---|
| `/blocker` | `http://localhost:8080` | 登录 / 注册 |
| `/api` | `http://localhost:8080` | 业务接口 |
| `/rag` | `http://localhost:8080` | 知识库 |
| `/ai` | `http://localhost:8080` | 对话 / Agent / 流式 |

> 改完 `vite.config.js` 必须重启 dev server，代理配置不热更新。

---

## 六、生产部署

`npm run build` 产物 `dist/` 由 Nginx 托管，反向代理到后端容器。`nginx.conf` 中两处不能漏：

1. **`try_files $uri $uri/ /index.html;`** —— 前端用历史模式路由，直接访问 `/report` 这类深链接需要回退到 `index.html`；
2. **`/ai` 的 SSE 配置**：`proxy_buffering off`、`proxy_http_version 1.1`、清空 `Connection` 头 —— 否则流式响应会被缓冲成一次性返回。

容器化构建见 `Dockerfile`（多阶段：node 构建 → nginx 托管）。

---

## 七、常见问题

| 现象 | 原因 | 处理 |
|---|---|---|
| 页面空白 / 刷新 404 | Nginx 缺少 `try_files` 回退 | 补上回退规则 |
| 流式回答一次性蹦出来 | Nginx 缓冲未关闭 | 给 `/ai` 加 `proxy_buffering off` |
| 界面卡在「思考中」 | 未收到 `event:done`（或错误判断连接关闭） | 检查后端 `finish()` 是否覆盖全部终态 |
| 登录后立即跳回登录页 | token 未写入或过期（默认 7 天） | 清理 `localStorage` 重新登录 |
| 3D 模型不显示 | `assetsInclude` 缺失或模型路径错 | 检查 Vite 配置与静态资源路径 |
