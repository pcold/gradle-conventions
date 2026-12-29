package conventions.rules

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

    override fun visitArrayAccessExpression(expression: KtArrayAccessExpression) {
        super.visitArrayAccessExpression(expression)
        val receiver = expression.arrayExpression ?: return
        if (!analyze(expression) { receiver.expressionType?.isSubtypeOf(list) == true }) return
        val message = "`${expression.text}` throws outside the bounds of the list; use getOrNull or check the bounds, " +
            "or suppress it with a reason where the size is proven"
        report(Finding(Entity.from(expression), message))
    }
}
