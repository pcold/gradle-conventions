package conventions

import conventions.rules.RouteDispatcherShape
import conventions.rules.SealedResultError
import conventions.rules.SilentQueryParam
import conventions.rules.TransactorInWithContext
import dev.detekt.api.RuleSet
import dev.detekt.api.RuleSetId
import dev.detekt.api.RuleSetProvider

class SharedRuleSetProvider : RuleSetProvider {
    override val ruleSetId = RuleSetId("conventions")

    override fun instance(): RuleSet =
        RuleSet(ruleSetId, listOf(::RouteDispatcherShape, ::SealedResultError, ::SilentQueryParam, ::TransactorInWithContext))
}
