package com.wanmu.netdoctor.core.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.Socket

/** TCP 端口扫描 + Banner 抓取 + 服务/风险识别。 */
object PortScan {

    data class Result(
        val port: Int,
        val open: Boolean,
        val service: String,
        val banner: String,
        val latencyMs: Double,
        val risk: String,
    )

    /** 端口 → 服务名（常见 100 个，覆盖 Web/数据库/远程/邮件/工控等）。 */
    private val services: Map<Int, String> = mapOf(
        21 to "FTP", 22 to "SSH", 23 to "Telnet", 25 to "SMTP", 53 to "DNS",
        67 to "DHCP", 69 to "TFTP", 80 to "HTTP", 81 to "HTTP-Alt", 88 to "Kerberos",
        110 to "POP3", 111 to "RPCbind", 123 to "NTP", 135 to "MS-RPC", 137 to "NetBIOS-NS",
        138 to "NetBIOS-DGM", 139 to "NetBIOS-SSN", 143 to "IMAP", 161 to "SNMP", 162 to "SNMP-Trap",
        389 to "LDAP", 443 to "HTTPS", 445 to "SMB", 465 to "SMTPS", 500 to "IKE",
        514 to "Syslog", 515 to "LPD", 548 to "AFP", 554 to "RTSP", 587 to "SMTP-Submission",
        623 to "IPMI", 631 to "IPP", 636 to "LDAPS", 873 to "Rsync", 902 to "VMware",
        989 to "FTPS-Data", 990 to "FTPS", 993 to "IMAPS", 995 to "POP3S",
        1080 to "SOCKS", 1433 to "MSSQL", 1521 to "Oracle", 1723 to "PPTP",
        1883 to "MQTT", 2049 to "NFS", 2181 to "Zookeeper", 2375 to "Docker",
        2376 to "Docker-TLS", 3000 to "Grafana/Node", 3128 to "Squid", 3260 to "iSCSI",
        3306 to "MySQL", 3389 to "RDP", 3690 to "SVN", 4369 to "Erlang-EPMD",
        4444 to "Metasploit", 4848 to "GlassFish", 5000 to "HTTP-Alt", 5060 to "SIP",
        5061 to "SIP-TLS", 5222 to "XMPP", 5353 to "mDNS", 5432 to "PostgreSQL",
        5555 to "ADB", 5601 to "Kibana", 5672 to "RabbitMQ", 5900 to "VNC",
        5985 to "WinRM", 5986 to "WinRM-TLS", 6379 to "Redis", 6443 to "K8s-API",
        7001 to "WebLogic", 7077 to "Spark", 8000 to "HTTP-Alt", 8009 to "AJP",
        8080 to "HTTP-Proxy", 8081 to "HTTP-Alt", 8088 to "Hadoop-YARN", 8090 to "HTTP-Alt",
        8161 to "ActiveMQ", 8443 to "HTTPS-Alt", 8888 to "HTTP-Alt", 9000 to "PHP-FPM",
        9042 to "Cassandra", 9090 to "Prometheus", 9092 to "Kafka", 9200 to "Elasticsearch",
        9300 to "ES-Transport", 9418 to "Git", 9443 to "HTTPS-Alt", 10000 to "Webmin",
        11211 to "Memcached", 15672 to "RabbitMQ-Mgmt", 27017 to "MongoDB", 27018 to "MongoDB",
        30000 to "GitLab", 50000 to "SAP", 50070 to "HDFS-NameNode", 61616 to "ActiveMQ-OpenWire",
    )

    fun serviceName(port: Int): String = services[port] ?: "未知"

    /** 高风险端口：明文/弱认证/常见入侵面。 */
    private val highRisk = setOf(23, 135, 137, 139, 445, 3389, 5900, 6379, 9200, 11211, 2375, 27017, 5555)
    private val midRisk = setOf(21, 22, 25, 53, 111, 1433, 3306, 5432, 8080, 10000)

    fun risk(port: Int): String = when {
        port in highRisk -> "高风险"
        port in midRisk -> "中风险"
        port in services -> "低风险"
        else -> "未知"
    }

    /** 能主动吐 banner 的端口，抓取时给更长时间。 */
    private val bannerPorts = setOf(21, 22, 23, 25, 110, 143, 554, 587, 993, 995, 3306, 6379, 8080, 3690, 27017)

    suspend fun scan(
        host: String,
        ports: IntArray,
        concurrency: Int = 128,
        timeoutMs: Int = 800,
        grabBanner: Boolean = true,
        onFound: (Result) -> Unit = {},
    ): List<Result> = withContext(Dispatchers.IO) {
        val sem = Semaphore(concurrency.coerceIn(1, 512))
        val out = java.util.Collections.synchronizedList(mutableListOf<Result>())
        coroutineScope {
            ports.map { port ->
                async(Dispatchers.IO) {
                    sem.withPermit {
                        val r = probe(host, port, timeoutMs, grabBanner)
                        if (r.open) {
                            out += r
                            onFound(r)
                        }
                    }
                }
            }.awaitAll()
        }
        out.sortedBy { it.port }
    }

    private fun probe(host: String, port: Int, timeoutMs: Int, grabBanner: Boolean): Result {
        val t0 = System.nanoTime()
        try {
            Socket().use { s ->
                s.connect(InetSocketAddress(host, port), timeoutMs)
                val latency = (System.nanoTime() - t0) / 1_000_000.0
                var banner = ""
                if (grabBanner) {
                    banner = try {
                        s.soTimeout = if (port in bannerPorts) 900 else 350
                        val reader = BufferedReader(InputStreamReader(s.inputStream))
                        buildString {
                            var n = 0
                            while (n < 512) {
                                val ch = reader.read()
                                if (ch < 0) break
                                val c = ch.toChar()
                                if (c == '\r' || c == '\n') break
                                if (c.isISOControl()) break
                                append(c)
                                n++
                            }
                        }.trim()
                    } catch (_: Throwable) {
                        ""
                    }
                }
                return Result(port, true, serviceName(port), banner, latency, risk(port))
            }
        } catch (_: Throwable) {
            return Result(port, false, serviceName(port), "", -1.0, risk(port))
        }
    }

    /** 常用端口集合（常规扫描 1-1024 的压缩版，兼顾速度与覆盖）。 */
    fun commonPorts(): IntArray = intArrayOf(
        21, 22, 23, 25, 53, 69, 80, 81, 110, 111, 123, 135, 137, 139, 143, 161, 389, 443, 445,
        465, 500, 514, 515, 548, 554, 587, 623, 631, 636, 873, 902, 993, 995, 1080, 1433, 1521,
        1723, 1883, 2049, 2181, 2375, 3000, 3128, 3260, 3306, 3389, 3690, 4369, 4848, 5000, 5060,
        5222, 5353, 5432, 5555, 5601, 5672, 5900, 5985, 5986, 6379, 6443, 7001, 8000, 8009, 8080,
        8081, 8088, 8090, 8443, 8888, 9000, 9042, 9090, 9092, 9200, 9418, 10000, 11211, 15672, 27017,
    )

    fun range(from: Int, to: Int): IntArray {
        val a = from.coerceIn(1, 65535)
        val b = to.coerceIn(a, 65535)
        return IntArray(b - a + 1) { a + it }
    }
}
