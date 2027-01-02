package dev.pmcb.conventions.rules

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.Rule
import dev.detekt.api.config
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtDeclarationContainer
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtIfExpression
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtPsiUtil
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtThisExpression
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.jetbrains.kotlin.psi.psiUtil.parents

class RouteDispatcherShape(config: Config) :
    Rule(config, "Routing mounts route functions, and each of those has one line per verb.") {
    private val routeFunctionSuffix: String by config("Routes")

    override fun visitKtFile(file: KtFile) {
        require(routeFunctionSuffix.isNotBlank()) { "RouteDispatcherShape needs a `routeFunctionSuffix` that is not blank." }
        super.visitKtFile(file)
    }

    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)
        if (expression.calleeName() != "routing") return
        val message = "`routing` holds only calls to route functions; move this into a `Route.xxx$routeFunctionSuffix()` function"
        expression.lambdaStatements().flatMap { unmounted(it) }.forEach { report(Finding(Entity.from(it), message)) }
    }

    override fun visitNamedFunction(function: KtNamedFunction) {
        super.visitNamedFunction(function)
        if (!isRouteFunction(function)) return
        val handlers = function.handlersInScope()
        function.collectDescendantsOfType<KtCallExpression> { it.calleeName() in verbs && it.lambda() != null && it.isOnThis() }
            .filter { call -> call.parents.filterIsInstance<KtNamedFunction>().firstOrNull(::isRouteFunction) == function }
            .filterNot { call -> call.lambdaStatements().singleOrNull()?.withoutThis()?.calleeName() in handlers }
            .forEach { call ->
                val message = "the body of `${call.calleeName()}` must be one call to a private `RoutingContext` function in this file"
                report(Finding(Entity.from(call), message))
            }
    }

    private fun isRouteFunction(function: KtNamedFunction): Boolean =
        function.receiverTypeReference?.text in routeTypes && function.name?.endsWith(routeFunctionSuffix) == true

    private fun unmounted(statement: KtExpression): List<KtExpression> {
        val call = statement.call()
        return when {
            statement.mountedName()?.endsWith(routeFunctionSuffix) == true -> emptyList()
            call?.calleeName() == "route" -> call.lambdaStatements().flatMap(::unmounted)
            statement is KtIfExpression && statement.`else` == null -> statement.then?.let(::unmounted).orEmpty()
            statement is KtBlockExpression -> statement.statements.flatMap(::unmounted)
            else -> listOf(statement)
        }
    }
}

private val routeTypes = setOf("Route", "Routing")

private val verbs = setOf("get", "post", "put", "patch", "delete", "head", "options")

private fun KtExpression.call(): KtCallExpression? =
    (if (this is KtQualifiedExpression) selectorExpression else this) as? KtCallExpression

private fun KtExpression.calleeName(): String? = (this as? KtCallExpression)?.calleeExpression?.text

private fun KtExpression.withoutThis(): KtExpression? =
    if (this is KtQualifiedExpression && receiverExpression is KtThisExpression) selectorExpression else this

private fun KtCallExpression.isOnThis(): Boolean {
    val qualified = parent as? KtQualifiedExpression
    return qualified?.selectorExpression != this || qualified.receiverExpression is KtThisExpression
}

private fun KtCallExpression.lambda(): KtLambdaExpression? =
    valueArguments.map { KtPsiUtil.deparenthesize(it.getArgumentExpression()) }.filterIsInstance<KtLambdaExpression>().lastOrNull()

private fun KtCallExpression.lambdaStatements(): List<KtExpression> = lambda()?.bodyExpression?.statements.orEmpty()

private fun KtExpression.mountedName(): String? {
    val name = call()?.calleeName()
    return if (this is KtQualifiedExpression && name == "invoke") receiverExpression.text.substringAfterLast('.') else name
}

private fun KtNamedFunction.handlersInScope(): Set<String> =
    parents.filterIsInstance<KtDeclarationContainer>().flatMap { it.declarations }
        .flatMap { if (it is KtObjectDeclaration && it.isCompanion()) it.declarations else listOf(it) }
        .filterIsInstance<KtNamedFunction>()
        .filter { it.hasModifier(KtTokens.PRIVATE_KEYWORD) && it.receiverTypeReference?.text == "RoutingContext" }
        .mapNotNull { it.name }.toSet()
