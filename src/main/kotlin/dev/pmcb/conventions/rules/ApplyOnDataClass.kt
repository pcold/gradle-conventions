package dev.pmcb.conventions.rules

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.analysis.api.symbols.KaNamedClassSymbol
import org.jetbrains.kotlin.analysis.api.types.KaClassType
import org.jetbrains.kotlin.psi.KtCallExpression

class ApplyOnDataClass(config: Config) :
    Rule(config, "A data class is varied with copy(), not configured with apply."),
    RequiresAnalysisApi {
    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)
        if (!analyze(expression) { configuresDataClass(expression) }) return
        report(Finding(Entity.from(expression), "`apply` on a data class; use copy() with named arguments"))
    }

    private fun KaSession.configuresDataClass(expression: KtCallExpression): Boolean {
        if (resolvedCallableName(expression) != "kotlin.apply") return false
        val type = expression.expressionType?.let { normalized(it) } as? KaClassType
        val receiver = type?.symbol as? KaNamedClassSymbol ?: return false
        return receiver.isData && receiver.classKind.isClass
    }
}
