package dev.pmcb.conventions.rules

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
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtThrowExpression
import org.jetbrains.kotlin.psi.psiUtil.anyDescendantOfType
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.jetbrains.kotlin.psi.psiUtil.parents

class CaughtExceptionLogging(config: Config) :
    Rule(config, "A caught exception is rethrown, or logged at warn or error with the throwable attached."),
    RequiresAnalysisApi {
    private val loggerTypes: List<String> by config(listOf("io.github.oshai.kotlinlogging.KLogger", "org.slf4j.Logger"))

    override fun visitCatchSection(catchClause: KtCatchClause) {
        super.visitCatchSection(catchClause)
        val body = catchClause.catchBody ?: return
        if (body.anyDescendantOfType<KtThrowExpression> { it.runsIn(catchClause) }) return
        val caught = catchClause.catchParameter?.name
        val logCalls = body.collectDescendantsOfType<KtCallExpression> { it.runsIn(catchClause) && isLogCall(it) }
        if (logCalls.any { it.level() in visibleLevels && it.attaches(caught) }) return
        logCalls.forEach { call ->
            val message = if (call.attaches(caught)) {
                "a caught exception is logged at ${call.level()}; log it at warn or error"
            } else {
                "this log drops the caught exception; pass it as the throwable"
            }
            report(Finding(Entity.from(call), message))
        }
        if (logCalls.isEmpty()) {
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

private fun KtElement.runsIn(catchClause: KtCatchClause): Boolean = catchClause === parents.first {
    it is KtCatchClause || it is KtNamedFunction || it is KtLambdaExpression && it.parent is KtProperty
}

private fun KtCallExpression.level(): String? = when (val name = calleeExpression?.text) {
    "at", "atLevel" -> {
        val argument = valueArguments.find { it.getArgumentName()?.asName?.asString() == "level" } ?: valueArguments.firstOrNull()
        argument?.getArgumentExpression()?.text?.substringAfterLast('.')
    }
    "catching", "throwing" -> "error"
    else -> name?.removePrefix("at")
}?.lowercase()

private fun KtCallExpression.attaches(caught: String?): Boolean {
    val chain = parents.takeWhile { it is KtQualifiedExpression }.lastOrNull() ?: this
    return hasArgument(caught) ||
        chain.anyDescendantOfType<KtCallExpression> { it.calleeExpression?.text == "setCause" && it.hasArgument(caught) } ||
        anyDescendantOfType<KtBinaryExpression> { it.left?.text?.substringAfterLast('.') == "cause" && it.right.isReferenceTo(caught) }
}

private fun KtCallExpression.hasArgument(name: String?): Boolean {
    val values = valueArguments.map { it.getArgumentExpression() }.filterNot { it is KtLambdaExpression }
    return values.firstOrNull().isReferenceTo(name) || values.lastOrNull().isReferenceTo(name)
}

private fun KtExpression?.isReferenceTo(name: String?): Boolean = this is KtNameReferenceExpression && getReferencedName() == name
