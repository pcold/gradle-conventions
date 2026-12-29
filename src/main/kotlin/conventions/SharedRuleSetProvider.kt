package conventions

import conventions.rules.FullyQualifiedReference
import conventions.rules.NonLocalReturn
import conventions.rules.ThrowingCast
import conventions.rules.TypeEncodedName
import dev.detekt.api.RuleSet
import dev.detekt.api.RuleSetId
import dev.detekt.api.RuleSetProvider

class SharedRuleSetProvider : RuleSetProvider {
    override val ruleSetId = RuleSetId("conventions")

    override fun instance(): RuleSet =
        RuleSet(ruleSetId, listOf(::FullyQualifiedReference, ::NonLocalReturn, ::ThrowingCast, ::TypeEncodedName))
}
