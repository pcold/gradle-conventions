package conventions.rules

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import dev.detekt.api.config
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtLambdaExpression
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
        val type = callables(expression).map { it.classId?.asFqNameString() }.firstOrNull { it in names } ?: return
        val enclosing = expression.parents.filterIsInstance<KtLambdaExpression>()
            .mapNotNull { it.getStrictParentOfType<KtCallExpression>() }
        if (enclosing.none { call -> callables(call).any { it.asSingleFqName().asString() == "kotlinx.coroutines.withContext" } }) return
        val message = "a $type call inside `withContext`; drop the `withContext`, because $type picks its own dispatcher"
        report(Finding(Entity.from(expression), message))
    }

    @OptIn(KaExperimentalApi::class)
    private fun callables(call: KtCallExpression): List<CallableId> = analyze(call) {
        val function = call.resolveSymbol() ?: return@analyze emptyList()
        (sequenceOf(function) + function.allOverriddenSymbols).mapNotNull { it.callableId }.toList()
    }
}
