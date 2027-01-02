package dev.pmcb.conventions.ktor

import dev.pmcb.conventions.result.Result
import io.ktor.client.request.get
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class QueryParamsTest {
    @Test
    fun readsAnOptionalParameter() {
        fun read(query: String) = read(query) { optionalQueryParam("limit", String::toIntOrNull) }
        assertEquals(Result.Ok(5), read("?limit=5"))
        assertEquals(Result.Ok(null), read(""))
        assertEquals(Result.Err(QueryParamError.Invalid("limit")), read("?limit=five"))
        assertEquals(Result.Err(QueryParamError.Invalid("limit")), read("?limit="))
    }

    @Test
    fun readsARequiredParameter() {
        fun read(query: String) = read(query) { requiredQueryParam("limit", String::toIntOrNull) }
        assertEquals(Result.Ok(5), read("?limit=5"))
        assertEquals(Result.Err(QueryParamError.Missing("limit")), read(""))
        assertEquals(Result.Err(QueryParamError.Invalid("limit")), read("?limit=five"))
    }

    private fun <T> read(query: String, parameter: ApplicationCall.() -> T): T {
        val values = mutableListOf<T>()
        testApplication {
            routing {
                get("/items") {
                    values += call.parameter()
                    call.respondText("")
                }
            }
            client.get("/items$query")
        }
        return values.single()
    }
}
