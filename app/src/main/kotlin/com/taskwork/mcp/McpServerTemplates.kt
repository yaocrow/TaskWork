package com.taskwork.mcp

/**
 * Editable first-party templates. They are intentionally marked unverified: the remote MCP
 * ecosystem changes quickly and a hard-coded endpoint must never be presented as "connected"
 * before the user tests it on their own account.
 */
data class McpServerTemplate(
    val key: String,
    val name: String,
    val displayName: String,
    val endpointUrl: String,
    val headerTemplate: String,
    val note: String
)

object McpServerTemplates {
    val all: List<McpServerTemplate> = listOf(
        McpServerTemplate(
            key = "context7",
            name = "context7",
            displayName = "Context7 文档",
            endpointUrl = "https://mcp.context7.com/mcp",
            headerTemplate = "Authorization: Bearer <YOUR_CONTEXT7_API_KEY>",
            note = "查询库文档和 API 用法。也支持 OAuth（https://mcp.context7.com/mcp/oauth）；本应用使用 API Key 请求头，保存前请按官网说明核对。"
        ),
        McpServerTemplate(
            key = "github",
            name = "github",
            displayName = "GitHub",
            endpointUrl = "https://api.githubcopilot.com/mcp/",
            headerTemplate = "Authorization: Bearer <YOUR_GITHUB_PAT>",
            note = "仓库、Issue、PR 与代码搜索。建议保持只读模式；写操作会在执行前要求人工确认。端点以 GitHub 官方文档为准。"
        ),
        McpServerTemplate(
            key = "exa_search",
            name = "exa",
            displayName = "Exa 联网搜索",
            endpointUrl = "https://mcp.exa.ai/mcp",
            headerTemplate = "",
            note = "网页搜索与正文抓取。免密额度可直接测试；需要更高额度时，在鉴权头中填写 x-api-key: <YOUR_EXA_API_KEY>。服务端另支持 OAuth，本应用暂用请求头或免密。"
        ),
        McpServerTemplate(
            key = "tavily_search",
            name = "tavily",
            displayName = "Tavily 联网搜索",
            endpointUrl = "https://mcp.tavily.com/mcp/",
            headerTemplate = "",
            note = "AI 搜索、新闻、正文提取与站点爬取。免密额度可直接测试；需要更高额度时，在鉴权头中填写 Authorization: Bearer <YOUR_TAVILY_API_KEY>。服务端另支持 OAuth，本应用暂用请求头或免密。"
        ),
        McpServerTemplate(
            key = "custom",
            name = "custom_mcp",
            displayName = "自定义 MCP 服务器",
            endpointUrl = "",
            headerTemplate = "",
            note = "只支持公网远程 Streamable HTTP MCP。地址必须是 https://；不允许内网、局域网和云元数据地址，鉴权信息写入请求头。"
        )
    )

    fun byKey(key: String): McpServerTemplate? = all.firstOrNull { it.key == key }

    fun toConfig(template: McpServerTemplate, now: Long = System.currentTimeMillis()): McpServerConfig =
        McpServerConfig(
            name = template.name,
            displayName = template.displayName,
            endpointUrl = template.endpointUrl,
            enabled = false,
            readOnly = true,
            requireConfirmation = true,
            templateKey = template.key,
            createdAt = now,
            updatedAt = now
        )
}