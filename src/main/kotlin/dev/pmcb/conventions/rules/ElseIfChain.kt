package dev.pmcb.conventions.rules

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.Rule
import dev.detekt.api.config
import org.jetbrains.kotlin.psi.KtIfExpression
import org.jetbrains.kotlin.psi.psiUtil.getStrictParentOfType

class ElseIfChain(config: Config) : Rule(config, "Multi-branch logic is a `when` expression.") {
    private val maxBranches: Int by config(2)

    override fun visitIfExpression(expression: KtIfExpression) {
        super.visitIfExpression(expression)
        if (expression.getStrictParentOfType<KtIfExpression>()?.`else` === expression) return
        val links = generateSequence(expression) { it.`else` as? KtIfExpression }.toList()
        val branches = links.size + if (links.last().`else` == null) 0 else 1
        if (branches <= maxBranches) return
        report(Finding(Entity.from(expression), "an if / else if chain of $branches branches; use `when`"))
    }
}
