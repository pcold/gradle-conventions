package conventions.rules

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import dev.detekt.api.config
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.analysis.api.symbols.KaCallableSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaClassLikeSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaTypeAliasSymbol
import org.jetbrains.kotlin.analysis.api.types.KaClassType
import org.jetbrains.kotlin.idea.references.mainReference
import org.jetbrains.kotlin.psi.KtCallableReferenceExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtImportList
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtSimpleNameExpression
import org.jetbrains.kotlin.psi.psiUtil.getReceiverExpression

private const val RESULT = "kotlin.Result"
private const val COMPANION = "$RESULT.Companion"

class ForbiddenKotlinResult(config: Config) :
    Rule(config, "A function reports an expected failure through its own type, not kotlin.Result."),
    RequiresAnalysisApi {
    private val replacementType: String by config("")

    override fun visitImportList(importList: KtImportList) = Unit

    override fun visitSimpleNameExpression(expression: KtSimpleNameExpression) {
        super.visitSimpleNameExpression(expression)
        if (expression !is KtNameReferenceExpression) return
        val reported = analyze(expression) { usesResult(expression) && expression.qualifier()?.let { usesResult(it) } != true }
        if (!reported) return
        val replacement = if (replacementType.isBlank()) "a sealed result type or a nullable value" else "`$replacementType`"
        report(Finding(Entity.from(expression), "$RESULT is forbidden; use $replacement instead"))
    }

    private fun KaSession.usesResult(name: KtNameReferenceExpression): Boolean = when (val symbol = name.mainReference.resolveToSymbol()) {
        is KaTypeAliasSymbol -> (symbol.expandedType.fullyExpandedType as? KaClassType)?.classId?.asFqNameString() == RESULT
        is KaClassLikeSymbol -> symbol.classId?.asFqNameString() in setOf(RESULT, COMPANION)
        is KaCallableSymbol -> symbol.callableId?.let {
            it.classId?.asFqNameString() == COMPANION || it.asSingleFqName().asString() == "kotlin.runCatching"
        } == true
        else -> false
    }
}

private fun KtNameReferenceExpression.qualifier(): KtNameReferenceExpression? {
    val receiver: KtExpression? = (parent as? KtCallableReferenceExpression)?.receiverExpression ?: getReceiverExpression()
    return (if (receiver is KtQualifiedExpression) receiver.selectorExpression else receiver) as? KtNameReferenceExpression
}
