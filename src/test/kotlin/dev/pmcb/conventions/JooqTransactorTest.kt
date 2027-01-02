package dev.pmcb.conventions

import dev.pmcb.conventions.harness.ConsumerBuild
import dev.pmcb.conventions.harness.PinnedCheckout
import dev.pmcb.conventions.harness.WarmTestKit
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.readText
import kotlin.io.path.writeText

@ExtendWith(WarmTestKit::class)
class JooqTransactorTest {
    @TempDir
    lateinit var projectDir: Path

    @Test
    fun passesTheTransactionRuleWithoutConfiguration() {
        writeSettings("includeBuild(\"${PinnedCheckout.path}\")")
        val lint = listOf("alias(conventions.plugins.detekt)", "alias(conventions.plugins.ktlint)", "id(\"dev.pmcb.conventions.kotlin-lint\")")
        writeModule(lint, "dependencies { implementation(conventions.kotlinx.coroutines.core) }")
        val documentation = Path.of(System.getProperty("user.dir"), "docs/conventions/dev.pmcb.conventions.jooq.md").readText()
        val example = documentation.substringAfter("## Transactor").substringAfter("```kotlin\n").substringBefore("```")
        write("src/main/kotlin/sample/Widgets.kt", "package sample\n\n$example")
        val editorConfig = mapOf("checkEditorConfig" to "It reads .editorconfig files that Gradle does not track.")
        ConsumerBuild(projectDir, alwaysRuns = editorConfig).succeeds("detekt", "ktlintMainSourceSetCheck")

        write("src/main/kotlin/sample/Report.kt", violation)
        val failed = ConsumerBuild(projectDir).failsOnce("[TransactorInWithContext]", "detekt")
        val findings = Regex("""(\w+)\.kt:\d+:\d+ .* \[(\w+)]""").findAll(failed.output).map { it.groupValues.drop(1) }.toSet()
        assertEquals(setOf(listOf("Report", "TransactorInWithContext")), findings, failed.output)
    }

    @Test
    fun runsTransactionsInTheSharedPostgres() {
        writeSettings()
        val dependencies = """
            testConventions { testcontainersPostgresEnabled = true }
            dependencies {
                testImplementation(conventions.kotlinx.coroutines.core)
                testImplementation(conventions.postgres)
            }
            tasks.test { testLogging.events("passed") }
        """.trimIndent()
        writeModule(listOf("id(\"dev.pmcb.conventions.testing\")"), dependencies)
        write("src/test/kotlin/sample/TransactorSpec.kt", spec)
        val tested = ConsumerBuild(projectDir, injectPlugins = true).succeeds("test")
        assertEquals(7, Regex("""TransactorSpec > .* PASSED""").findAll(tested.output).count(), tested.output)
    }

    @Test
    fun rejectsAPomThatNamesTheLibrary() {
        writeSettings()
        val publication = """
            publishing.publications {
                create<MavenPublication>("module") { from(components["java"]) }
                create<MavenPublication>("migrations") { artifact(file("db/migration/V1__widget.sql")) }
            }
        """.trimIndent()
        writeModule(listOf("`maven-publish`"), publication)
        val build = ConsumerBuild(projectDir, injectPlugins = true)
        build.succeedsOnce("generatePomFileForMigrationsPublication")
        val message = "The POM of :generatePomFileForModulePublication names dev.pmcb:jooq-transactor, which no public repository has. " +
            "Do not publish a module that applies dev.pmcb.conventions.jooq."
        build.failsOnce(message, "generatePomFileForModulePublication")
    }

    @Test
    fun findsTheLibraryWhereverTheBuildDeclaresRepositories() {
        val central = "repositories { mavenCentral() }"
        listOf(
            "" to central,
            central to "",
            central to central,
            "$central\nrepositoriesMode = RepositoriesMode.PREFER_SETTINGS" to central,
            "$central\nrepositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS" to "",
        ).forEach { (shared, own) ->
            writeSettings(extra = "dependencyResolutionManagement {\n$shared\n}")
            write(
                "build.gradle.kts",
                """
                plugins { `java-library` }
                $own
                dependencies { implementation("dev.pmcb:jooq-transactor:${PinnedCheckout.VERSION}") }
                tasks.register("libraries") {
                    val names = configurations.runtimeClasspath.map { files -> files.incoming.files.map { it.name } }
                    doLast { println(names.get()) }
                }
                """.trimIndent(),
            )
            val output = ConsumerBuild(projectDir, injectPlugins = true).succeedsOnce("libraries").output
            listOf("jooq-transactor-${PinnedCheckout.VERSION}.jar", "jooq-3.", "kotlinx-coroutines-core-jvm-").forEach {
                assertTrue(output.contains(it), "$shared $own $output")
            }
        }
    }

    private fun writeSettings(pluginSource: String = "", extra: String = "") {
        write("gradle.properties", "conventions.version=0.1.0\norg.gradle.jvmargs=-Xmx1g\nkotlin.internal.collectFUSMetrics=false\n")
        val source = "pluginManagement {\n$pluginSource\nrepositories { gradlePluginPortal() }\n}\n"
        write("settings.gradle.kts", "${source}plugins { id(\"dev.pmcb.conventions.settings\") }\nrootProject.name = \"sample\"\n$extra\n")
        write("db/migration/V1__widget.sql", "create table widget (id uuid primary key, label text not null);\n")
    }

    private fun writeModule(plugins: List<String>, extra: String) {
        val all = listOf("alias(conventions.plugins.kotlin.jvm)", "id(\"dev.pmcb.conventions.jooq\")") + plugins
        val settings = """
            repositories { mavenCentral() }
            kotlin { jvmToolchain(21) }
            jooqConventions {
                migrationsDirectory = layout.projectDirectory.dir("db/migration")
                schemaName = "sample"
                packageName = "sample.jooq"
            }
        """.trimIndent()
        write("build.gradle.kts", "plugins {\n${all.joinToString("\n")}\n}\n$settings\n$extra\n")
    }

    private fun write(path: String, text: String) {
        val file = projectDir.resolve(path)
        file.parent.createDirectories()
        file.writeText(text)
    }

    private companion object {
        val violation = """
            package sample

            import dev.pmcb.jooq.Transactor
            import kotlinx.coroutines.Dispatchers
            import kotlinx.coroutines.withContext
            import sample.jooq.tables.references.WIDGET

            suspend fun report(transactor: Transactor): Int =
                withContext(Dispatchers.IO) { transactor.read { it.fetchCount(WIDGET) } }
        """.trimIndent() + "\n"
        val spec = """
            package sample

            import dev.pmcb.jooq.Transactor
            import io.kotest.assertions.throwables.shouldThrow
            import io.kotest.core.spec.style.FunSpec
            import io.kotest.matchers.shouldBe
            import io.kotest.matchers.string.shouldContain
            import kotlinx.coroutines.async
            import kotlinx.coroutines.awaitAll
            import org.jooq.DSLContext
            import org.jooq.SQLDialect
            import org.jooq.exception.DataAccessException
            import org.jooq.impl.DSL
            import org.postgresql.ds.PGSimpleDataSource
            import org.testcontainers.postgresql.PostgreSQLContainer
            import org.testcontainers.utility.DockerImageName
            import sample.jooq.tables.references.WIDGET
            import java.util.Properties
            import java.util.UUID
            import java.util.concurrent.atomic.AtomicInteger
            import kotlin.time.Duration
            import kotlin.time.Duration.Companion.milliseconds

            class TransactorSpec : FunSpec({
                val settings = Properties().apply {
                    TransactorSpec::class.java.getResourceAsStream("/conventions/postgres.properties")!!.use(::load)
                }
                val image = DockerImageName.parse(settings.getProperty("image")).asCompatibleSubstituteFor("postgres")
                val postgres = PostgreSQLContainer(image).also { it.start() }
                afterSpec { postgres.stop() }
                val source = PGSimpleDataSource().apply {
                    setUrl(postgres.jdbcUrl)
                    user = postgres.username
                    password = postgres.password
                }
                val dsl = DSL.using(source, SQLDialect.POSTGRES)
                dsl.execute("create schema sample; create table sample.widget (id uuid primary key, label text not null)")
                val transactor = Transactor(dsl, maxPoolSize = 2)

                fun DSLContext.add() = insertInto(WIDGET).set(WIDGET.ID, UUID.randomUUID()).set(WIDGET.LABEL, "new").execute()
                suspend fun state(block: suspend () -> Unit) = shouldThrow<DataAccessException> { block() }.sqlState()
                beforeTest { dsl.deleteFrom(WIDGET).execute() }

                test("update commits, or rolls back and rethrows") {
                    transactor.update { it.add() } shouldBe 1
                    val failure = IllegalStateException("stop")
                    shouldThrow<IllegalStateException> {
                        transactor.update {
                            it.add()
                            throw failure
                        }
                    } shouldBe failure
                    dsl.fetchCount(WIDGET) shouldBe 1
                }
                test("update wraps an exception that is not a RuntimeException") {
                    val failure = Exception("refused")
                    shouldThrow<DataAccessException> {
                        transactor.update {
                            it.add()
                            throw failure
                        }
                    }.cause shouldBe failure
                    dsl.fetchCount(WIDGET) shouldBe 0
                }
                test("get and read reject writes") {
                    state { transactor.get { it.add() } } shouldBe "25006"
                    state { transactor.read { it.add() } } shouldBe "25006"
                }
                test("only read keeps one snapshot") {
                    fun counts(transaction: DSLContext) = List(2) { transaction.fetchCount(WIDGET).also { dsl.add() } }
                    transactor.get(::counts) shouldBe listOf(0, 1)
                    transactor.read(::counts) shouldBe listOf(2, 2)
                }
                test("statements in reads and lock waits in updates time out") {
                    val impatient = Transactor(dsl, 1, readTimeout = 100.milliseconds, lockTimeout = 100.milliseconds)
                    state { impatient.get { it.execute("select pg_sleep(5)") } } shouldBe "57014"
                    state { impatient.read { it.execute("select pg_sleep(5)") } } shouldBe "57014"
                    transactor.update { holder ->
                        holder.execute("lock table sample.widget")
                        shouldThrow<DataAccessException> {
                            kotlinx.coroutines.runBlocking { impatient.update { it.add() } }
                        }.sqlState() shouldBe "55P03"
                    }
                }
                test("transactions leave the caller's thread and never exceed the pool size") {
                    val running = AtomicInteger()
                    val caller = Thread.currentThread()
                    val seen = List(6) {
                        async {
                            transactor.get {
                                val active = running.incrementAndGet()
                                it.execute("select pg_sleep(0.2)")
                                running.decrementAndGet()
                                active to (Thread.currentThread() == caller)
                            }
                        }
                    }.awaitAll()
                    seen.maxOf { it.first } shouldBe 2
                    seen.any { it.second } shouldBe false
                }
                test("a timeout that Postgres would ignore is rejected") {
                    shouldThrow<IllegalArgumentException> { Transactor(dsl, 1, readTimeout = Duration.ZERO) }
                        .message shouldContain "readTimeout"
                    shouldThrow<IllegalArgumentException> { Transactor(dsl, 1, lockTimeout = Duration.INFINITE) }
                        .message shouldContain "lockTimeout"
                }
            })
        """.trimIndent() + "\n"
    }
}
