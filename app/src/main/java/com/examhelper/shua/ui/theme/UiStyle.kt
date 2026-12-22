package com.examhelper.shua.ui.theme

/**
 * 应用视觉风格预设。
 * 除配色外，同时驱动排版字体、圆角几何、描边粗细、阴影层级与顶/底栏结构材质。
 */
enum class UiStyle(
    val id: String,
    val label: String,
    val subtitle: String
) {
    WARM_PAPER("warm_paper", "暖纸赤陶", "羊皮纸 · 液态玻璃"),
    E_INK("e_ink", "极简水墨", "纯白纸墨 · 零阴影线框"),
    SWISS_GRID("swiss_grid", "瑞士包豪斯", "钴蓝朱红 · 几何网格"),
    CLASSIC_CLEAN("classic_clean", "极简原生", "浅灰白卡 · 经典蓝"),
    OXFORD_STUDY("oxford_study", "复古书房", "学院墨绿 · 暖金衬线"),
    NORDIC_SLATE("nordic_slate", "北欧极夜", "冷调蓝灰 · 冰晶玻璃"),
    SAKURA_GLASS("sakura_glass", "樱雪透粉", "清透樱粉 · 柔光玻璃"),
    CREAM_PUDDING("cream_pudding", "奶芙布丁", "奶油鹅黄 · 软萌圆角");

    companion object {
        fun fromId(id: String?): UiStyle = entries.firstOrNull { it.id == id } ?: WARM_PAPER
    }
}
