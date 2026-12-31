package com.examhelper.shua.data.analytics

internal fun releaseUsagePolicy() = UsagePolicy(
    enabled = true, overseas = true, version = "2.0", scope = "public-1",
    reviewedDigest = "e4c2bad28b40f6399a069f82d19d04d07a0e0ed06ea065f8d9db45c37730e610",
    notice = TransferNotice(
        recipientVersion = "cf-1", scopeVersion = "public-1",
        recipient = "Cloudflare, Inc.（美国）",
        region = "请求可能由全球边缘节点处理，D1 数据库位于亚太区域，未限定具体国家。关联公司、分包商和技术支持可能从美国、欧洲经济区等地访问，适用法律和维权条件可能不同。分处理者名单见 https://www.cloudflare.com/gdpr/subprocessors/ 。",
        contact = "开发者 xu.tianhao@outlook.com，境外接收方 privacyquestions@cloudflare.com 。",
        purposeAndMethod = "通过 HTTPS 向 stats.naatsumeee.top 发送每日汇总。Cloudflare Workers 处理请求和限流，安装标识经密钥散列后在 D1 关联多日记录。管理员查看活跃、留存、使用时长、功能覆盖率、版本及导入表现等汇总。小样本会隐藏，安装记录仍可关联。",
        fields = "随机安装标识、日期、版本、修订号、前台次数与时长、当天是否学习、功能类别和 OCR 性能分组，另有连接 IP 和请求时间。功能与 OCR 统计可分别关闭。不含题库、图片、个人答案、对话和 API Key。",
        retention = "本机待发最多 7 天。每日清理 45 天窗口外的明细和连续 90 天未活跃的安装索引。删除保护标记保留至删除日后第 8 天结束。D1 历史恢复窗口 7 天，网络日志和底层备份的具体期限尚未核实。",
        rights = "可在设置 → 关于 → 隐私与使用统计撤回并联网请求删除，完成前请保留应用数据。可向上述邮箱申请查阅、复制、更正、限制或删除，也可投诉。开发者将在 15 个工作日内核查反馈并可协助联系接收方。请勿发送安装凭据、密钥或题库。"
    )
)
