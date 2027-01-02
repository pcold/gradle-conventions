package dev.pmcb.conventions.rules

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.analysis.api.resolution.singleFunctionCallOrNull
import org.jetbrains.kotlin.analysis.api.resolution.symbol
import org.jetbrains.kotlin.psi.KtCallElement
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtExpression

class PositionalBoolean(config: Config) :
    Rule(config, "A Boolean argument is passed by name."),
    RequiresAnalysisApi {
    private val contractChecks = setOf("kotlin.require", "kotlin.check")

    override fun visitKtElement(element: KtElement) {
        super.visitKtElement(element)
        if (element !is KtCallElement) return
        element.valueArguments.filterNot { it.isNamed() }.mapNotNull { it.getArgumentExpression() }.forEach { argument ->
            val name = analyze(element) { booleanParameterName(element, argument) }
            if (name != null) report(Finding(Entity.from(argument), "a positional Boolean; pass it as `$name = …`"))
        }
    }

    private fun KaSession.booleanParameterName(element: KtCallElement, argument: KtExpression): String? {
        val call = element.resolveToCall()?.singleFunctionCallOrNull() ?: return null
        val parameter = call.valueArgumentMapping[argument]?.symbol ?: return null
        if (!parameter.returnType.isBooleanType || parameter.isVararg || !call.symbol.hasStableParameterNames) return null
        return parameter.name.asString().takeIf { call.symbol.callableId?.asSingleFqName()?.asString() !in contractChecks }
    }
}
