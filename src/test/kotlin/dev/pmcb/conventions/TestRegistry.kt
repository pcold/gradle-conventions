package dev.pmcb.conventions

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.HexFormat
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.zip.GZIPOutputStream
import kotlin.concurrent.thread

object TestRegistry {
    private const val MANIFEST = "application/vnd.docker.distribution.manifest.v2+json"
    private val path = Regex("/v2/(.+)/(manifests|blobs|blobs/uploads)/([^/]*)")
    private val content = ConcurrentHashMap<String, ByteArray>()
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getByName("localhost"), 0), 0).apply {
        createContext("/v2/") { exchange -> exchange.use(::handle) }
        executor = Executors.newCachedThreadPool { task -> Thread(task).apply { isDaemon = true } }
        thread(isDaemon = true, block = ::start)
    }

    val address = "localhost:${server.address.port}"
    val baseImage = publishBase("sample/jre")

    fun manifest(image: String, tag: String): String? = content["${image.removePrefix("$address/")}/$tag"]?.decodeToString()

    fun digest(bytes: ByteArray): String =
        "sha256:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))

    fun publishBase(image: String): String {
        val files = image.toByteArray().copyOf(1024)
        val layer = ByteArrayOutputStream().also { bytes -> GZIPOutputStream(bytes).use { it.write(files) } }.toByteArray()
        val config = """
            {"architecture":"amd64","os":"linux",
             "config":{"Env":["PATH=/opt/java/bin"],"Entrypoint":["/base.sh"],"Cmd":["sh"]},
             "rootfs":{"type":"layers","diff_ids":["${digest(files)}"]}}
        """.trimIndent().toByteArray()
        val manifest = """
            {"schemaVersion":2,"mediaType":"$MANIFEST",
             "config":{"mediaType":"application/vnd.docker.container.image.v1+json","size":${config.size},"digest":"${digest(config)}"},
             "layers":[{"mediaType":"application/vnd.docker.image.rootfs.diff.tar.gzip","size":${layer.size},"digest":"${digest(layer)}"}]}
        """.trimIndent().toByteArray()
        listOf(layer, config).forEach { content[digest(it)] = it }
        content["$image/${digest(manifest)}"] = manifest
        return "$address/$image@${digest(manifest)}"
    }

    private fun handle(exchange: HttpExchange) {
        val match = path.matchEntire(exchange.requestURI.path)
        val body = exchange.requestBody.readBytes()
        if (match == null) return exchange.respond(200)
        val (image, kind, reference) = match.destructured
        val upload = "/v2/$image/blobs/uploads/${reference.ifEmpty { UUID.randomUUID().toString() }}"
        when (exchange.requestMethod) {
            "POST" -> exchange.respond(202, "Location" to upload)
            "PATCH" -> {
                content[upload] = body
                exchange.respond(202, "Location" to upload)
            }
            "PUT" -> {
                if (kind == "manifests") content["$image/$reference"] = body
                else content[exchange.requestURI.query.substringAfter("digest=")] = content.remove(upload)!!
                exchange.respond(201)
            }
            else -> {
                val found = content[if (kind == "manifests") "$image/$reference" else reference]
                if (found == null) exchange.respond(404) else exchange.respond(200, "Content-Type" to MANIFEST, body = found)
            }
        }
    }

    private fun HttpExchange.respond(status: Int, vararg headers: Pair<String, String>, body: ByteArray = ByteArray(0)) {
        headers.forEach { (name, value) -> responseHeaders.add(name, value) }
        if (requestMethod == "HEAD") responseHeaders.add("Content-Length", "${body.size}")
        sendResponseHeaders(status, if (requestMethod == "HEAD" || body.isEmpty()) -1 else body.size.toLong())
        if (requestMethod != "HEAD" && body.isNotEmpty()) responseBody.write(body)
    }
}
