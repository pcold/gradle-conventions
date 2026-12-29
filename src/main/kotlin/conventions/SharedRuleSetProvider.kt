package conventions

import conventions.rules.ApplyOnDataClass
import conventions.rules.ChainDepth
import conventions.rules.ElseIfChain
import conventions.rules.ListIndexing
import conventions.rules.PositionalBoolean
import dev.detekt.api.RuleSet
import dev.detekt.api.RuleSetId
import dev.detekt.api.RuleSetProvider

class SharedRuleSetProvider : RuleSetProvider {
    override val ruleSetId = RuleSetId("conventions")

    override fun instance(): RuleSet =
        RuleSet(ruleSetId, listOf(::ApplyOnDataClass, ::ChainDepth, ::ElseIfChain, ::ListIndexing, ::PositionalBoolean))
}
