package dev.pmcb.conventions.rules

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import dev.detekt.api.config
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.psi.KtArrayAccessExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtParenthesizedExpression
import org.jetbrains.kotlin.psi.KtPostfixExpression
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtSafeQualifiedExpression

class ChainDepth(config: Config) :
    Rule(config, "A chain has at most `maxLinks` `?.` operators and at most `maxLinks` scope functions in a row."),
    RequiresAnalysisApi {
    private val maxLinks: Int by config(3)
    private val scopeFunctions = setOf("let", "also", "run", "apply", "with").map { "kotlin.$it" }

    override fun visitQualifiedExpression(expression: KtQualifiedExpression) {
        super.visitQualifiedExpression(expression)
        if (continues(expression)) return
        val chain = generateSequence<KtExpression>(expression) { it.receiver() }.toList().asReversed()
        val safeCalls = chain.count { it is KtSafeQualifiedExpression }
        if (safeCalls > maxLinks) {
            report(Finding(Entity.from(expression), "$safeCalls `?.` operators in one expression; extract a named val"))
        }
        val scopeRun = chain.filterNot { it is KtParenthesizedExpression || it is KtPostfixExpression }
            .map { if (it is KtQualifiedExpression) it.selectorExpression else it }
            .runningFold(0) { run, step -> if (isScopeFunction(step)) run + 1 else 0 }
            .max()
        if (scopeRun > maxLinks) {
            report(Finding(Entity.from(expression), "$scopeRun scope functions in a row; extract a named val"))
        }
    }

    private fun continues(expression: KtExpression): Boolean =
        generateSequence(expression) { child -> (child.parent as? KtExpression)?.takeIf { it.receiver() === child } }
            .drop(1).any { it is KtQualifiedExpression }

    private fun KtExpression.receiver(): KtExpression? = when (this) {
        is KtQualifiedExpression -> receiverExpression
        is KtArrayAccessExpression -> arrayExpression
        is KtParenthesizedExpression -> expression
        is KtPostfixExpression -> baseExpression
        else -> null
    }

    private fun isScopeFunction(step: KtExpression?): Boolean =
        step is KtCallExpression && analyze(step) { resolvedCallableName(step) } in scopeFunctions
}
