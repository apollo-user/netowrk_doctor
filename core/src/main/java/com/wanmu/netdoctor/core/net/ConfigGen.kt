package com.wanmu.netdoctor.core.net

/** 网络配置生成器：只生成 CLI 文本，不连接设备、不下发。 */
object ConfigGen {

    enum class Vendor(val label: String) {
        HUAWEI("华为 VRP"),
        H3C("H3C Comware"),
        CISCO("Cisco IOS"),
        RUIJIE("锐捷 RGOS"),
    }

    fun vlanAccess(
        vendor: Vendor,
        vlanId: Int,
        vlanName: String,
        ifacePrefix: String,
        portFrom: Int,
        portTo: Int,
        description: String,
    ): String {
        val name = vlanName.ifBlank { "VLAN$vlanId" }
        val sb = StringBuilder()
        when (vendor) {
            Vendor.HUAWEI -> {
                sb.appendLine("system-view")
                sb.appendLine("vlan $vlanId")
                sb.appendLine(" description $name")
                sb.appendLine("quit")
                for (p in portFrom..portTo) {
                    if (!validPort(ifacePrefix, p)) continue
                    sb.appendLine("interface $ifacePrefix$p")
                    sb.appendLine(" description $description")
                    sb.appendLine(" port link-type access")
                    sb.appendLine(" port default vlan $vlanId")
                    sb.appendLine(" undo shutdown")
                    sb.appendLine("quit")
                }
                sb.appendLine("save force")
            }
            Vendor.H3C -> {
                sb.appendLine("system-view")
                sb.appendLine("vlan $vlanId")
                sb.appendLine(" name $name")
                sb.appendLine("quit")
                for (p in portFrom..portTo) {
                    if (!validPort(ifacePrefix, p)) continue
                    sb.appendLine("interface $ifacePrefix$p")
                    sb.appendLine(" description $description")
                    sb.appendLine(" port link-type access")
                    sb.appendLine(" port access vlan $vlanId")
                    sb.appendLine(" undo shutdown")
                    sb.appendLine("quit")
                }
                sb.appendLine("save force")
            }
            Vendor.CISCO -> {
                sb.appendLine("configure terminal")
                sb.appendLine("vlan $vlanId")
                sb.appendLine(" name $name")
                sb.appendLine("exit")
                for (p in portFrom..portTo) {
                    if (!validPort(ifacePrefix, p)) continue
                    sb.appendLine("interface $ifacePrefix$p")
                    sb.appendLine(" description $description")
                    sb.appendLine(" switchport mode access")
                    sb.appendLine(" switchport access vlan $vlanId")
                    sb.appendLine(" no shutdown")
                    sb.appendLine("exit")
                }
                sb.appendLine("end")
                sb.appendLine("write memory")
            }
            Vendor.RUIJIE -> {
                sb.appendLine("configure terminal")
                sb.appendLine("vlan $vlanId")
                sb.appendLine(" name $name")
                sb.appendLine("exit")
                for (p in portFrom..portTo) {
                    if (!validPort(ifacePrefix, p)) continue
                    sb.appendLine("interface $ifacePrefix$p")
                    sb.appendLine(" description $description")
                    sb.appendLine(" switchport mode access")
                    sb.appendLine(" switchport access vlan $vlanId")
                    sb.appendLine(" no shutdown")
                    sb.appendLine("exit")
                }
                sb.appendLine("end")
                sb.appendLine("write")
            }
        }
        return sb.toString()
    }

    fun trunk(
        vendor: Vendor,
        iface: String,
        allowedVlans: String,
        nativeVlan: Int?,
        description: String,
    ): String {
        val sb = StringBuilder()
        when (vendor) {
            Vendor.HUAWEI -> {
                sb.appendLine("system-view")
                sb.appendLine("interface $iface")
                sb.appendLine(" description $description")
                sb.appendLine(" port link-type trunk")
                sb.appendLine(" port trunk allow-pass vlan $allowedVlans")
                if (nativeVlan != null && nativeVlan > 0) {
                    sb.appendLine(" port trunk pvid vlan $nativeVlan")
                }
                sb.appendLine(" undo shutdown")
                sb.appendLine("quit")
                sb.appendLine("save force")
            }
            Vendor.H3C -> {
                sb.appendLine("system-view")
                sb.appendLine("interface $iface")
                sb.appendLine(" description $description")
                sb.appendLine(" port link-type trunk")
                sb.appendLine(" port trunk permit vlan $allowedVlans")
                if (nativeVlan != null && nativeVlan > 0) {
                    sb.appendLine(" port trunk pvid vlan $nativeVlan")
                }
                sb.appendLine(" undo shutdown")
                sb.appendLine("quit")
                sb.appendLine("save force")
            }
            Vendor.CISCO, Vendor.RUIJIE -> {
                sb.appendLine("configure terminal")
                sb.appendLine("interface $iface")
                sb.appendLine(" description $description")
                sb.appendLine(" switchport trunk encapsulation dot1q")
                sb.appendLine(" switchport mode trunk")
                sb.appendLine(" switchport trunk allowed vlan $allowedVlans")
                if (nativeVlan != null && nativeVlan > 0) {
                    sb.appendLine(" switchport trunk native vlan $nativeVlan")
                }
                sb.appendLine(" no shutdown")
                sb.appendLine("exit")
                sb.appendLine("end")
                sb.appendLine(if (vendor == Vendor.CISCO) "write memory" else "write")
            }
        }
        return sb.toString()
    }

    fun acl(
        vendor: Vendor,
        aclId: Int,
        rules: List<AclRule>,
        applyToIface: String,
        direction: String,
    ): String {
        val sb = StringBuilder()
        val dir = if (direction.equals("in", true)) "inbound" else "outbound"
        when (vendor) {
            Vendor.HUAWEI, Vendor.H3C -> {
                sb.appendLine("system-view")
                sb.appendLine("acl number $aclId")
                rules.forEach { r ->
                    sb.appendLine(
                        " rule ${if (r.allow) "permit" else "deny"} " +
                            "${r.protocol.lowercase()} source ${r.source} " +
                            if (r.dest.isBlank() || r.dest == "any") "" else "destination ${r.dest}"
                    )
                }
                sb.appendLine("quit")
                if (applyToIface.isNotBlank()) {
                    sb.appendLine("interface $applyToIface")
                    val v = if (vendor == Vendor.HUAWEI) {
                        if (direction.equals("in", true)) "traffic-filter inbound acl $aclId" else "traffic-filter outbound acl $aclId"
                    } else {
                        if (direction.equals("in", true)) "packet-filter $aclId inbound" else "packet-filter $aclId outbound"
                    }
                    sb.appendLine(" $v")
                    sb.appendLine("quit")
                }
                sb.appendLine("save force")
            }
            Vendor.CISCO, Vendor.RUIJIE -> {
                sb.appendLine("configure terminal")
                sb.appendLine("ip access-list extended ACL_$aclId")
                rules.forEach { r ->
                    sb.appendLine(
                        " ${if (r.allow) "permit" else "deny"} ${r.protocol.lowercase()} " +
                            "${r.source} ${if (r.dest.isBlank() || r.dest == "any") "any" else r.dest}"
                    )
                }
                sb.appendLine("exit")
                if (applyToIface.isNotBlank()) {
                    sb.appendLine("interface $applyToIface")
                    sb.appendLine(" ip access-group ACL_$aclId ${if (dir == "inbound") "in" else "out"}")
                    sb.appendLine("exit")
                }
                sb.appendLine("end")
                sb.appendLine(if (vendor == Vendor.CISCO) "write memory" else "write")
            }
        }
        return sb.toString()
    }

    data class AclRule(
        val allow: Boolean,
        val protocol: String,
        val source: String,
        val dest: String,
        val note: String = "",
    )

    private fun validPort(prefix: String, p: Int): Boolean = p in 0..127
}
