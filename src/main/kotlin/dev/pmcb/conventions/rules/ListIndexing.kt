package dev.pmcb.conventions.rules

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.psi.KtArrayAccessExpression

class ListIndexing(config: Config) :
    Rule(config, "A list is not indexed without a bounds check."),
    RequiresAnalysisApi {
    private val list = ClassId.fromString("kotlin/collections/List")
    private val int = ClassId.fromString("kotlin/Int")

    override fun visitArrayAccessExpression(expression: KtArrayAccessExpression) {
        super.visitArrayAccessExpression(expression)
        val receiver = expression.arrayExpression ?: return
        val index = expression.indexExpressions.singleOrNull() ?: return
        val indexesList = analyze(expression) {
            receiver.expressionType?.isSubtypeOf(list) == true && index.expressionType?.isSubtypeOf(int) == true
        }
        if (!indexesList) return
        val message = "`${expression.text}` throws outside the bounds of the list; use getOrNull or check the bounds, " +
            "or suppress it with a reason where the size is proven"
        report(Finding(Entity.from(expression), message))
    }
}
