package dev.pmcb.conventions.rules

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import dev.detekt.api.config
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.analysis.api.resolution.singleFunctionCallOrNull
import org.jetbrains.kotlin.analysis.api.resolution.symbol
import org.jetbrains.kotlin.analysis.api.types.KaClassType
import org.jetbrains.kotlin.analysis.api.types.KaType
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtPsiUtil
import org.jetbrains.kotlin.psi.psiUtil.getStrictParentOfType
import org.jetbrains.kotlin.psi.psiUtil.parents

class TransactorInWithContext(config: Config) :
    Rule(config, "A transaction runs on the dispatcher of its transaction type."),
    RequiresAnalysisApi {
    private val transactionType: String by config("")
    private val transactionTypes: List<String> by config(emptyList())
    private var names: Set<String> = emptySet()

    override fun visitKtFile(file: KtFile) {
        names = qualifiedNames("TransactorInWithContext", "transactionType", transactionType, transactionTypes)
        super.visitKtFile(file)
    }

    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)
        val type = analyze(expression) { owners(expression) }.firstOrNull { it in names } ?: return
        val enclosing = expression.parents.filterIsInstance<KtLambdaExpression>()
            .mapNotNull { it.getStrictParentOfType<KtCallExpression>() }
        if (enclosing.none { analyze(it) { mayChangeDispatcher(it) && !isInTransactionType(it) } }) return
        val message = "a call on `$type` inside `withContext`; drop the `withContext`, because `$type` picks its own dispatcher"
        report(Finding(Entity.from(expression), message))
    }

    private fun KaSession.mayChangeDispatcher(call: KtCallExpression): Boolean {
        if (resolvedCallableName(call) != "kotlinx.coroutines.withContext") return false
        val context = call.valueArguments.map { KtPsiUtil.deparenthesize(it.getArgumentExpression()) }
            .firstOrNull { it !is KtLambdaExpression }
        val type = context?.expressionType?.let { normalized(it) } ?: return true
        val supertypes = type.allSupertypes.mapNotNull { className(it) }.toSet()
        val name = className(type)
        return CONTEXT_ELEMENT !in supertypes || name == null || name == BASE_ELEMENT || DISPATCHER_ELEMENT in supertypes + name
    }

    private fun KaSession.isInTransactionType(call: KtCallExpression): Boolean =
        call.parents.filterIsInstance<KtClassOrObject>().mapNotNull { it.classSymbol?.defaultType }
            .any { type -> selfAndSupertypes(type).any { className(it) in names } }

    private fun KaSession.owners(expression: KtCallExpression): List<String> {
        val call = expression.resolveToCall()?.singleFunctionCallOrNull() ?: return emptyList()
        val function = call.symbol
        val declaring = (sequenceOf(function) + function.allOverriddenSymbols)
            .mapNotNull { it.callableId?.classId?.asFqNameString() }.filter { it != "kotlin.Any" }.toList()
        val inheriting = call.dispatchReceiver?.type?.let { selfAndSupertypes(it) }.orEmpty()
            .filter { type -> selfAndSupertypes(type).any { className(it) in declaring } }
        return declaring + inheriting.mapNotNull { className(it) }
    }

    private fun KaSession.selfAndSupertypes(type: KaType): List<KaType> =
        normalized(type).let { listOf(it) + it.allSupertypes }

    private fun className(type: KaType): String? = (type as? KaClassType)?.classId?.asFqNameString()

    private companion object {
        const val BASE_ELEMENT = "kotlin.coroutines.AbstractCoroutineContextElement"
        const val CONTEXT_ELEMENT = "kotlin.coroutines.CoroutineContext.Element"
        const val DISPATCHER_ELEMENT = "kotlin.coroutines.ContinuationInterceptor"
    }
}
