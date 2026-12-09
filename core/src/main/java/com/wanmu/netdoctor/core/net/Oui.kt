package com.wanmu.netdoctor.core.net

/**
 * MAC 厂商（OUI）本地库。
 * 说明：完整 IEEE OUI 库约 3.5 万条，这里内置最常见的移动/路由/安防/虚拟化厂商前缀，
 * 未命中时返回"未知厂商"，并提示可用在线查询补充（IP 信息检测里的 API 配置复用）。
 */
object Oui {

    private val table: Map<String, String> = mapOf(
        // 华为 / 荣耀
        "00E0FC" to "华为", "002568" to "华为", "781DBA" to "华为",
        "88E3AB" to "华为", "24699C" to "华为", "D0D04B" to "华为",
        "AC853D" to "华为", "F44C7F" to "华为", "48435A" to "华为", "78D752" to "华为",
        "24DAA3" to "荣耀", "B8BE45" to "荣耀", "9C7BEF" to "荣耀",
        // 小米 / 红米
        "34CE00" to "小米", "64B473" to "小米", "78DD08" to "小米", "8CBEBE" to "小米",
        "F0B429" to "小米", "286C07" to "小米", "50EC50" to "小米", "9C99A0" to "小米",
        "AC-C1-EE" to "小米", "0C1DAF" to "小米",
        // OPPO / vivo / 一加 / realme
        "B0E17B" to "OPPO", "0C8910" to "OPPO", "98E7F4" to "OPPO", "C0EEFB" to "OPPO",
        "7C6ADB" to "vivo", "3C9F94" to "vivo", "F8E5CE" to "vivo",
        "94652D" to "一加",
        "D8A4FA" to "realme",
        // 三星 / 苹果 / 联想
        "00E064" to "三星", "1C5A3E" to "三星", "5C0A5B" to "三星", "A0CB8B" to "三星",
        "F0D1A9" to "苹果", "3C15C2" to "苹果", "A4B197" to "苹果", "6C4008" to "苹果",
        "00E0B8" to "联想", "2C1F23" to "联想",
        // 路由 / 网络设备
        "6C5AB0" to "TP-Link", "A42BB0" to "TP-Link", "EC086B" to "TP-Link", "F4F26D" to "TP-Link",
        "C83A35" to "Tenda(腾达)", "1C4D70" to "Mercury(水星)", "0026F2" to "NETGEAR",
        "0018E7" to "Cisco", "000C29" to "VMware", "080027" to "VirtualBox",
        "00155D" to "Hyper-V", "525400" to "QEMU/KVM",
        "0022B0" to "H3C", "3C8CDE" to "H3C", "0CE838" to "锐捷",
        "001B21" to "Intel", "3C97AE" to "Intel", "7CB27D" to "Intel",
        "001A2B" to "GIGA-BYTE", "0024E8" to "Dell", "0021CC" to "Dell",
        "3C4A92" to "HP", "0025B3" to "HP", "0023AE" to "Dell",
        // 安防摄像头
        "BC1143" to "海康威视", "44A6E5" to "海康威视", "4C1FCC" to "海康威视",
        "001692" to "海康威视", "C0562D" to "海康威视",
        "3C2C30" to "大华", "001F57" to "大华", "E0508B" to "大华",
        "6C9F3B" to "宇视", "001C91" to "宇视",
        "001D9B" to "天地伟业", "0026F5" to "雄迈",
        // 物联网 / 开发板
        "B827EB" to "树莓派", "DCA632" to "树莓派", "0016E7" to "ESP32",
        "24A160" to "Espressif", "5CCF7F" to "Espressif",
        "B0F893" to "乐鑫 ESP", "84F3EB" to "Espressif",
        // 其他常用
        "001A11" to "Google", "F4F5D8" to "Google",
        "2C54CF" to "Amazon", "F0272D" to "Amazon",
        "000D3A" to "Microsoft", "0017FA" to "Microsoft",
        "001A8C" to "Xerox", "00E0DB" to "Nokia",
    )

    fun vendor(mac: String): String {
        val clean = mac.replace(Regex("[^0-9a-fA-F]"), "").uppercase()
        if (clean.length < 6) return "未知厂商"
        val key = clean.substring(0, 6)
        table[key]?.let { return it }
        return "未知厂商"
    }

    fun isRandomMac(mac: String): Boolean {
        val clean = mac.replace(Regex("[^0-9a-fA-F]"), "")
        if (clean.length < 2) return false
        val first = clean.substring(0, 2).toIntOrNull(16) ?: return false
        return (first and 0x02) != 0
    }

    fun format(mac: String, style: String): String {
        val clean = mac.replace(Regex("[^0-9a-fA-F]"), "")
        if (clean.length != 12) return mac
        return when (style) {
            "colon" -> clean.chunked(2).joinToString(":") { it.uppercase() }
            "dash" -> clean.chunked(2).joinToString("-") { it.uppercase() }
            "plain" -> clean.uppercase()
            "dot" -> clean.chunked(4).joinToString(".") { it.uppercase() }
            else -> clean.chunked(2).joinToString(":") { it.uppercase() }
        }
    }
}
