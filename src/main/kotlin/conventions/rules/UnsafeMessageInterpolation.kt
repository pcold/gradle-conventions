package conventions.rules

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import dev.detekt.api.config
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.analysis.api.resolution.symbol
import org.jetbrains.kotlin.analysis.api.symbols.KaPropertySymbol
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtReturnExpression
import org.jetbrains.kotlin.psi.KtStringTemplateEntryWithExpression
import org.jetbrains.kotlin.psi.KtStringTemplateExpression
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType

private const val EVENT_MESSAGE = "io.github.oshai.kotlinlogging.KLoggingEventBuilder.message"

class UnsafeMessageInterpolation(config: Config) :
    Rule(config, "A log or failure message interpolates only constants and values of safe types."),
    RequiresAnalysisApi {
    private val additionalMessageCalls: List<String> by config(emptyList())
    private val additionalSafeTypes: List<String> by config(emptyList())
    private var calls = MessageCalls(emptyList())
    private var values = SafeValues(emptyList())

    override fun visitKtFile(file: KtFile) {
        calls = MessageCalls(additionalMessageCalls)
        values = SafeValues(additionalSafeTypes)
        super.visitKtFile(file)
    }

    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)
        analyze(expression) {
            messageArguments(expression).flatMap { it.results(expression.calleeExpression?.text) }.forEach { inspect(it) }
        }
    }

    @OptIn(KaExperimentalApi::class)
    override fun visitBinaryExpression(expression: KtBinaryExpression) {
        super.visitBinaryExpression(expression)
        val name = expression.left?.selectedName()?.takeIf { it.getReferencedName() == "message" } ?: return
        if (expression.operationToken != KtTokens.EQ && expression.operationToken != KtTokens.PLUSEQ) return
        analyze(expression) {
            val property = name.resolveSymbol() as? KaPropertySymbol
            if (property?.callableId?.asSingleFqName()?.asString() == EVENT_MESSAGE) expression.right?.let { inspect(it) }
        }
    }

    @OptIn(KaExperimentalApi::class)
    private fun KaSession.messageArguments(expression: KtCallExpression): Collection<KtExpression> {
        val call = expression.resolveCall() ?: return emptyList()
        val function = call.symbol
        val indexes = (sequenceOf(function) + function.allOverriddenSymbols).mapNotNull { it.callableId?.asSingleFqName()?.asString() }
            .flatMap { calls.messageIndexes(it, function.valueParameters.size) }.toSet()
        val names = indexes.mapNotNull { function.valueParameters.getOrNull(it)?.name }
        return call.valueArgumentMapping.filterValues { it.name in names }.keys
    }

    private fun KaSession.inspect(message: KtExpression) {
        if (message !is KtStringTemplateExpression) {
            if (with(values) { isConstant(message) }) return
            report(Finding(Entity.from(message), "this message is neither a constant nor a single string literal, so its content is unchecked"))
            return
        }
        message.entries.filterIsInstance<KtStringTemplateEntryWithExpression>().forEach { entry ->
            val reason = entry.expression?.let { with(values) { unsafeReason(it) } } ?: return@forEach
            val advice = "so this message can expose its content; interpolate only constants and values of safe types"
            report(Finding(Entity.from(message), "`${entry.text}` is $reason, $advice"))
        }
    }
}

private fun KtExpression.results(label: String?): List<KtExpression> {
    val body = (this as? KtLambdaExpression)?.bodyExpression ?: return listOf(this)
    val returned = body.collectDescendantsOfType<KtReturnExpression> { it.getLabelName() == label }.mapNotNull { it.returnedExpression }
    return returned + listOfNotNull(body.statements.lastOrNull()).filter { it !is KtReturnExpression }
}
