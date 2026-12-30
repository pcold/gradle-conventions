package conventions

import java.net.URLEncoder

internal object NpmProxy {
    private val defaultPorts = mapOf("http" to 80, "https" to 443)
    private val proxyVariables = setOf(
        "HTTP_PROXY", "HTTPS_PROXY", "PROXY", "NPM_CONFIG_PROXY", "NPM_CONFIG_HTTPS_PROXY", "NPM_CONFIG_HTTPS-PROXY",
    )
    private val bypassVariables = setOf("NO_PROXY", "NPM_CONFIG_NOPROXY")

    fun variables(environment: Set<String>): Map<String, String> {
        val names = environment.map { it.uppercase() }.toSet()
        if (names.any { it in proxyVariables }) return emptyMap()
        val proxies = defaultPorts.mapNotNull { (scheme, defaultPort) ->
            val host = System.getProperty("$scheme.proxyHost")?.trim().orEmpty()
            val port = System.getProperty("$scheme.proxyPort")?.trim()?.toIntOrNull() ?: defaultPort
            if (host.isEmpty()) null else "${scheme.uppercase()}_PROXY" to "http://${credentials(scheme)}$host:$port"
        }.toMap()
        val direct = defaultPorts.keys.mapNotNull { System.getProperty("$it.nonProxyHosts") }.flatMap { it.split('|') }.distinct()
        if (proxies.isEmpty() || direct.isEmpty() || names.any { it in bypassVariables }) return proxies
        return proxies + ("NO_PROXY" to direct.joinToString(",") { it.removePrefix("*") })
    }

    private fun credentials(scheme: String): String {
        val user = System.getProperty("$scheme.proxyUser") ?: return ""
        val password = System.getProperty("$scheme.proxyPassword") ?: return ""
        return "${encode(user)}:${encode(password)}@"
    }

    private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8).replace("+", "%20")
}
