package dev.pmcb.conventions

import java.net.URLEncoder

internal object NpmProxy {
    private val defaultPorts = mapOf("http" to 80, "https" to 443)
    private val loopbackHosts = listOf("localhost", "127.0.0.1", "[::1]")
    private val proxyVariables = setOf(
        "HTTP_PROXY", "HTTPS_PROXY", "PROXY", "NPM_CONFIG_PROXY", "NPM_CONFIG_HTTPS_PROXY", "NPM_CONFIG_HTTPS-PROXY",
    )
    private val bypassVariables = setOf("NO_PROXY", "NPM_CONFIG_NOPROXY")

    fun variables(environment: Set<String>): Map<String, String> {
        val names = environment.map { it.uppercase() }.toSet()
        val direct = property("http.nonProxyHosts").orEmpty().lowercase().split('|').map { it.trim() }.filter { it.isNotEmpty() }
        if ("*" in direct || names.any { it in proxyVariables }) return emptyMap()
        val proxies = defaultPorts.mapNotNull { (scheme, defaultPort) ->
            val host = property("$scheme.proxyHost").orEmpty()
            val port = property("$scheme.proxyPort")?.toIntOrNull()?.takeIf { it > 0 } ?: defaultPort
            val address = if (':' in host && !host.startsWith("[")) "[$host]" else host
            if (host.isEmpty()) null else "${scheme.uppercase()}_PROXY" to "http://${credentials(scheme)}$address:$port"
        }.toMap()
        if (proxies.isEmpty() || names.any { it in bypassVariables }) return proxies
        return proxies + ("NO_PROXY" to (direct + loopbackHosts).distinct().joinToString(",") { it.removePrefix("*") })
    }

    private fun credentials(scheme: String): String {
        val user = property("$scheme.proxyUser") ?: return ""
        val password = property("$scheme.proxyPassword") ?: return ""
        return "${encode(user)}:${encode(password)}@"
    }

    private fun property(name: String): String? = System.getProperty(name)?.trim()

    private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8).replace("+", "%20")
}
