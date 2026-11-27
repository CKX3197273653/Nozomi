import MarkdownIt from 'markdown-it'
import DOMPurify from 'dompurify'

/**
 * LLM 回答 → 安全 HTML
 *
 * 两道闸:
 *   ① html: false  —— markdown-it 不把原文里的 HTML 当标签, 而是转成纯文本
 *                     (用户 prompt 注入 <img onerror> 时, 到这一步已经是 &lt;img ...)
 *   ② DOMPurify    —— 拦 markdown-it 自己产出的危险物
 *                     ([x](javascript:alert(1)) 会生成 href="javascript:...", 只有它能拦)
 * 少任何一道都不够, 见 2026-11-27 讨论。
 */
const md = new MarkdownIt({
  html: false,
  linkify: true,
  breaks: true      // 必开: LLM 常只用单换行, CommonMark 默认把单换行当空格 -> 全挤成一段
})

// 外链一律新窗口 + noopener: 防止被打开的页面通过 window.opener 反向操作本页
const defaultLinkOpen = md.renderer.rules.link_open
  || ((tokens, idx, options, env, self) => self.renderToken(tokens, idx, options))

md.renderer.rules.link_open = (tokens, idx, options, env, self) => {
  tokens[idx].attrSet('target', '_blank')
  tokens[idx].attrSet('rel', 'noopener noreferrer')
  return defaultLinkOpen(tokens, idx, options, env, self)
}

export function renderMarkdown(text) {
  if (!text) return ''
  return DOMPurify.sanitize(md.render(String(text)), { USE_PROFILES: { html: true } })
}