package conventions

import conventions.rules.UnsafeMessageInterpolation
import dev.detekt.api.RuleSet
import dev.detekt.api.RuleSetId
import dev.detekt.api.RuleSetProvider

class SharedRuleSetProvider : RuleSetProvider {
    override val ruleSetId = RuleSetId("conventions")

    override fun instance(): RuleSet = RuleSet(ruleSetId, listOf(::UnsafeMessageInterpolation))
}
