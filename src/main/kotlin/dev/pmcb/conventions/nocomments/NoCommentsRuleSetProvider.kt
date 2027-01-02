package dev.pmcb.conventions.nocomments

import dev.detekt.api.RuleSet
import dev.detekt.api.RuleSetId
import dev.detekt.api.RuleSetProvider

class NoCommentsRuleSetProvider : RuleSetProvider {
    override val ruleSetId = RuleSetId("NoComments")

    override fun instance(): RuleSet = RuleSet(ruleSetId, listOf(::NoComments))
}
