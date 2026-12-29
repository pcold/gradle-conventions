package conventions.rules

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import dev.detekt.api.config
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtCatchClause
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtThrowExpression
import org.jetbrains.kotlin.psi.psiUtil.anyDescendantOfType
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.jetbrains.kotlin.psi.psiUtil.getStrictParentOfType
import org.jetbrains.kotlin.psi.psiUtil.parents

class CaughtExceptionLogging(config: Config) :
    Rule(config, "A caught exception is rethrown, or logged at warn or error with the throwable attached."),
    RequiresAnalysisApi {
    private val loggerTypes: List<String> by config(listOf("io.github.oshai.kotlinlogging.KLogger", "org.slf4j.Logger"))

    override fun visitCatchSection(catchClause: KtCatchClause) {
        super.visitCatchSection(catchClause)
        val body = catchClause.catchBody ?: return
        val logCalls = body.collectDescendantsOfType<KtCallExpression> { it.isDirectlyIn(catchClause) && isLogCall(it) }
        logCalls.forEach { call ->
            if (call.level() !in visibleLevels) {
                report(Finding(Entity.from(call), "a caught exception is logged at ${call.level()}; log it at warn or error"))
            }
            if (!call.attaches(catchClause.catchParameter?.name)) {
                report(Finding(Entity.from(call), "this log drops the caught exception; pass it as the throwable"))
            }
        }
        if (logCalls.isEmpty() && !body.anyDescendantOfType<KtThrowExpression> { it.isDirectlyIn(catchClause) }) {
            val message = "this catch swallows the exception; rethrow it, or log it at warn or error with the throwable"
            report(Finding(Entity.from(catchClause), message))
        }
    }

    @OptIn(KaExperimentalApi::class)
    private fun isLogCall(call: KtCallExpression): Boolean = call.level() in logLevels && analyze(call) {
        val function = call.resolveSymbol() ?: return@analyze false
        (sequenceOf(function) + function.allOverriddenSymbols).any { it.callableId?.classId?.asFqNameString() in loggerTypes }
    }
}

private val visibleLevels = setOf("warn", "error")

private val logLevels = visibleLevels + setOf("trace", "debug", "info")

private fun KtElement.isDirectlyIn(catchClause: KtCatchClause): Boolean = getStrictParentOfType<KtCatchClause>() === catchClause

private fun KtCallExpression.level(): String? = calleeExpression?.text?.removePrefix("at")?.lowercase()

private fun KtCallExpression.attaches(caught: String?): Boolean {
    val chain = parents.takeWhile { it is KtQualifiedExpression }.lastOrNull() ?: this
    return hasArgument(caught) ||
        chain.anyDescendantOfType<KtCallExpression> { it.calleeExpression?.text == "setCause" && it.hasArgument(caught) } ||
        anyDescendantOfType<KtBinaryExpression> { it.left?.text == "cause" && it.right.isReferenceTo(caught) }
}

private fun KtCallExpression.hasArgument(name: String?): Boolean = valueArguments.any { it.getArgumentExpression().isReferenceTo(name) }

private fun KtExpression?.isReferenceTo(name: String?): Boolean = this is KtNameReferenceExpression && getReferencedName() == name
