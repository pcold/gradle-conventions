package conventions.rules

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.Rule
import dev.detekt.api.config
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtSafeQualifiedExpression

class ChainDepth(config: Config) :
    Rule(config, "A chain has at most `maxLinks` `?.` operators and at most `maxLinks` scope functions in a row.") {
    private val maxLinks: Int by config(3)

    override fun visitQualifiedExpression(expression: KtQualifiedExpression) {
        super.visitQualifiedExpression(expression)
        if ((expression.parent as? KtQualifiedExpression)?.receiverExpression === expression) return
        val links = generateSequence(expression) { it.receiverExpression as? KtQualifiedExpression }.toList().asReversed()
        val safeCalls = links.count { it is KtSafeQualifiedExpression }
        if (safeCalls > maxLinks) {
            report(Finding(Entity.from(expression), "$safeCalls `?.` operators in one expression; extract a named val"))
        }
        val scopeFunctions = longestScopeFunctionRun(links)
        if (scopeFunctions > maxLinks) {
            report(Finding(Entity.from(expression), "$scopeFunctions scope functions in a row; extract a named val"))
        }
    }

    private fun longestScopeFunctionRun(links: List<KtQualifiedExpression>): Int {
        val startsScoped = links.first().receiverExpression.isCallTo(setOf("with", "run"))
        return links
            .map { it.selectorExpression.isCallTo(setOf("let", "also", "run", "apply")) }
            .runningFold(if (startsScoped) 1 else 0) { run, isScopeFunction -> if (isScopeFunction) run + 1 else 0 }
            .max()
    }

    private fun KtExpression?.isCallTo(names: Set<String>): Boolean =
        this is KtCallExpression && calleeExpression?.text in names && valueArguments.isNotEmpty()
}
