package com.examhelper.shua.data.analytics

// Internal owner-only build. Do not distribute this build or use its notice for public rollout.
internal const val OWNER_STATS_DOMAIN_PIN = "ac7ac41be0f0ae7929cc78a2d97b422accffab401843fb1aa989facf5eee33e9"
internal const val OWNER_1251_PIN = "13e4e0eba859a3ebb00b1beec32a5650678b6c28d125222736ea7cc41c6fbb98"

internal fun ownerPilotPolicy() = UsagePolicy(
    enabled = true, overseas = true, reviewedDigest = OWNER_STATS_DOMAIN_PIN,
    notice = TransferNotice(
        recipientVersion = "cf-owner-1", scopeVersion = "owner-1",
        recipient = "Cloudflare, Inc.（美国）",
        region = "Workers 全球边缘处理，D1 位于亚太，未限定国家。关联公司、分包商及支持人员可能从美国、欧洲经济区等地访问。当地法律及跨境行权条件可能不同。账户合同适用范围、具体访问地区仍待核实，仅限本人测试。",
        contact = "开发者 xu.tianhao@outlook.com；Cloudflare 隐私邮箱 privacyquestions@cloudflare.com，分处理者名单 https://www.cloudflare.com/gdpr/subprocessors/ 。",
        purposeAndMethod = "向 stats.naatsumeee.top（由 naatsumeee.top 后台处理） 以 HTTPS 提交按日汇总的记录。Workers 处理请求、安全限流并对安装标识作密钥散列，D1 关联各日记录以统计活跃安装、留存与使用体验。仅管理员查看，本次仅展示日、周、月活跃安装总数，含单人样本。",
        fields = "随机安装标识、日期、版本、修订号、前台次数和时长、是否学习、功能类别和 OCR 性能分组。连接涉及 IP、请求时间与测试包校验码。无题库、图片、作答内容、对话和 API Key。",
        retention = "本机待发最多 7 天，服务端按日清理 45 天窗口外的明细及连续 90 天未活跃的安装索引。删除保护标记保留至删除日后第 8 天结束。D1 恢复窗口 7 天，其他网络日志和底层备份期限尚未核实。",
        rights = "可在设置 → 关于 → 隐私与使用统计中撤回并联网请求删除，删除完成前请保留应用数据。可通过上述邮箱联系开发者或境外接收方，申请查阅、复制、更正、限制、删除或投诉。开发者将在 15 个工作日内核查反馈。请勿发送凭据或题库。"
    )
)
