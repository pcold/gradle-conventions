package dev.pmcb.conventions.rules

import dev.detekt.test.TestConfig
import dev.detekt.test.lint
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class RouteDispatcherShapeTest {
    @Test
    fun acceptsMountsUnderPrefixesConditionsAndNullableValues() {
        val body =
            """
            itemRoutes()
            route("/api") {
                orderRoutes(service)
                if (enabled) { debugRoutes(service) }
                if (enabled) debugRoutes(service)
            }
            support.debugRoutes?.invoke(this)
            this.itemRoutes()
            support.debugRoutes(this)
            this.route("/v2") { this.itemRoutes() }
            """.trimIndent()
        assertEquals(emptyList<String>(), routing(body))
    }

    @Test
    fun reportsAnythingElseInRouting() {
        val expected = "`routing` holds only calls to route functions; move this into a `Route.xxxRoutes()` function"
        listOf(
            "get(\"/x\") { call.respond(1) }",
            "route(\"/api\") { get(\"/x\") { list() } }",
            "println(1)",
            "if (enabled) debugRoutes() else otherRoutes()",
            "this.get(\"/x\") { list() }",
            "this.route(\"/api\") { support.install(this) }",
        ).forEach { assertEquals(listOf(expected), routing(it), it) }
    }

    @Test
    fun acceptsVerbsThatCallOnePrivateHandler() {
        val body = "get(\"/items\") { list(service) }\nroute(\"/nested\") {\n    post { this.list(service) }\n}"
        assertEquals(emptyList<String>(), messages("fun Route.itemRoutes(service: Service) {\n$body\n}\n$HANDLERS"))
    }

    @Test
    fun reportsVerbsWithAnyOtherBody() {
        listOf(
            "call.respond(1)",
            "list(service)\nlist(service)",
            "",
            "shared(service)",
            "helper(service)",
            "elsewhere(service)",
            "service.list()",
        ).forEach {
            val code = "fun Route.itemRoutes(service: Service) {\n    get(\"/items\") {\n$it\n    }\n}\n$HANDLERS"
            assertEquals(listOf("the body of `get` must be one call to a private `RoutingContext` function in this file"), messages(code), it)
        }
    }

    @Test
    fun checksRouteFunctionsOnRouting() {
        val route = "fun Routing.itemRoutes(service: Service) {"
        assertEquals(emptyList<String>(), messages("$route\n    get(\"/x\") { list(service) }\n}\n$HANDLERS"))
        assertEquals(1, messages("$route\n    get(\"/x\") { call.respond(1) }\n}\n$HANDLERS").size)
    }

    @Test
    fun findsHandlersInEnclosingClassesOnly() {
        val route = "fun Route.itemRoutes() {\n    get(\"/items\") { list() }\n}"
        val handler = "private suspend fun RoutingContext.list() = Unit"
        listOf(
            "class Items {\n$route\n$handler\n}",
            "object Items {\n$route\n$handler\n}",
            "class Items {\n$route\ncompanion object {\n$handler\n}\n}",
            "class Items {\ninner class Nested {\n$route\n}\n$handler\n}",
            "class Items {\n$route\n}\n$handler",
        ).forEach { assertEquals(emptyList<String>(), messages(it), it) }
        listOf(
            "class Items {\n$route\n}\nclass Orders {\n$handler\n}",
            "$route\nclass Orders {\n$handler\n}",
        ).forEach { assertEquals(1, messages(it).size, it) }
    }

    @Test
    fun ignoresVerbsOutsideRouteFunctionsAndCallsWithoutLambda() {
        listOf(
            "fun Route.other() {\n    get(\"/x\") { call.respond(1) }\n}",
            "fun itemRoutes() {\n    get(\"/x\") { call.respond(1) }\n}",
            "fun Route.itemRoutes(cache: Map<Int, Int>) {\n    cache.get(1)\n}",
        ).forEach { assertEquals(emptyList<String>(), messages(it), it) }
    }

    @Test
    fun ignoresVerbsOnOtherReceivers() {
        val route = "fun Route.itemRoutes(client: HttpClient) {"
        listOf("client.post(url) { setBody(frame) }", "client?.post(url) { setBody(frame) }").forEach {
            assertEquals(emptyList<String>(), messages("$route\n    webSocket(\"/x\") { $it }\n}"), it)
        }
        listOf("this.post(\"/x\") { call.respond(1) }", "this@itemRoutes.post(\"/x\") { call.respond(1) }").forEach {
            assertEquals(1, messages("$route\n    $it\n}").size, it)
        }
    }

    @Test
    fun checksLambdasInsideTheParentheses() {
        val route = "fun Route.itemRoutes(service: Service) {"
        listOf("get(\"/x\", { call.respond(1) })", "get(\"/x\", body = { call.respond(1) })", "get(body = { call.respond(1) }, path = \"/x\")")
            .forEach { assertEquals(1, messages("$route\n    $it\n}\n$HANDLERS").size, it) }
        assertEquals(emptyList<String>(), messages("$route\n    get(\"/x\", { list(service) })\n}\n$HANDLERS"))
        assertEquals(1, messages("fun Application.module() {\n    routing({ get(\"/x\") { list() } })\n}").size)
        assertEquals(1, routing("route(\"/api\", { get(\"/x\") { list() } })").size)
        assertEquals(emptyList<String>(), routing("route(\"/api\", { itemRoutes() })"))
    }

    @Test
    fun checksLambdasWithALabelOrAnAnnotation() {
        val route = "fun Route.itemRoutes(service: Service) {"
        listOf("handler@{ call.respond(1) }", "@Suppress(\"x\") { call.respond(1) }")
            .forEach { assertEquals(1, messages("$route\n    get(\"/x\") $it\n}\n$HANDLERS").size, it) }
        assertEquals(1, messages("$route\n    get(\"/x\", (handler@{ call.respond(1) }))\n}\n$HANDLERS").size)
        assertEquals(emptyList<String>(), messages("$route\n    get(\"/x\") handler@{ list(service) }\n}\n$HANDLERS"))
        assertEquals(1, messages("fun Application.module() {\n    routing setup@{ get(\"/x\") { list() } }\n}").size)
        assertEquals(1, routing("route(\"/api\") nested@{ get(\"/x\") { list() } }").size)
        assertEquals(emptyList<String>(), routing("route(\"/api\") nested@{ itemRoutes() }"))
    }

    @Test
    fun reportsAVerbInANestedRouteFunctionOnce() {
        val nested = "fun Route.innerRoutes() {\n    get(\"/x\") { call.respond(1) }\n}"
        assertEquals(1, messages("fun Route.itemRoutes() {\n$nested\n}").size)
        assertEquals(1, messages("fun Route.itemRoutes() {\n${nested.replace("innerRoutes", "inner")}\n}").size)
    }

    @Test
    fun usesTheConfiguredSuffix() {
        val suffix = "routeFunctionSuffix" to "Endpoints"
        assertEquals(emptyList<String>(), routing("itemEndpoints()", suffix))
        val expected = "`routing` holds only calls to route functions; move this into a `Route.xxxEndpoints()` function"
        assertEquals(listOf(expected), routing("itemRoutes()", suffix))
        assertEquals(1, messages("fun Route.itemEndpoints() {\n    get(\"/x\") { call.respond(1) }\n}", suffix).size)
        val failure = assertThrows(IllegalArgumentException::class.java) { routing("", "routeFunctionSuffix" to " ") }
        assertEquals("RouteDispatcherShape needs a `routeFunctionSuffix` that is not blank.", failure.message)
    }

    private fun routing(body: String, vararg options: Pair<String, Any>): List<String> =
        messages("fun Application.module() {\n    routing {\n$body\n    }\n}", *options)

    private fun messages(code: String, vararg options: Pair<String, Any>): List<String> =
        RouteDispatcherShape(TestConfig(*options)).lint(code, compile = false).map { it.message }

    private companion object {
        const val HANDLERS = """
            private suspend fun RoutingContext.list(service: Service) = Unit
            internal suspend fun RoutingContext.shared(service: Service) = Unit
            private fun helper(service: Service) = Unit
        """
    }
}
